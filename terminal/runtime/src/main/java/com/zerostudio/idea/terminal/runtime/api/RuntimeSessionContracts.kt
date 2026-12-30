package com.zerostudio.idea.terminal.runtime.api

import com.zerostudio.idea.terminal.runtime.session.TerminalSessionPhase
import kotlinx.coroutines.flow.Flow

enum class RuntimeSessionPurpose {
    INTERACTIVE,
    ONBOARDING,
    HEADLESS,
    SERVICE,
    BUILD,
    SHELL_PROVIDER,
}

sealed interface RuntimeLifecyclePolicy {
    data object Attached : RuntimeLifecyclePolicy
    data object ServiceOwned : RuntimeLifecyclePolicy
    data object Task : RuntimeLifecyclePolicy
    data object Persistent : RuntimeLifecyclePolicy
}

data class RuntimeSessionRequest(
    val rootfsId: RootfsId,
    val purpose: RuntimeSessionPurpose,
    val lifecycle: RuntimeLifecyclePolicy,
    val backendId: String? = null,
    val backendAuthorizationToken: String? = null,
    val backendArguments: List<String> = emptyList(),
    val command: List<String> = emptyList(),
    val workingDirectory: String = "/",
    val environment: Map<String, String> = emptyMap(),
    val ptySize: PtySize? = null,
    val resourcePolicy: RuntimeResourcePolicy = RuntimeResourcePolicy(),
    val clientId: RuntimeClientId,
    val labels: Map<String, String> = emptyMap(),
    val sessionId: RuntimeSessionId? = null,
) {
    init {
        require(backendArguments.size <= 256 && backendArguments.none { it.isBlank() || '\u0000' in it })
        require(command.size <= 4096 && command.none { '\u0000' in it })
        require(workingDirectory.startsWith("/") && '\u0000' !in workingDirectory)
        require(environment.size <= 512)
        require(environment.all { (key, value) ->
            key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value
        })
        require(labels.size <= 64)
        require(lifecycle !is RuntimeLifecyclePolicy.Persistent || purpose != RuntimeSessionPurpose.ONBOARDING) {
            "Onboarding sessions cannot outlive their deployment owner"
        }
    }
}

data class RuntimeSessionSnapshot(
    val sessionId: RuntimeSessionId,
    val rootfsId: RootfsId,
    val purpose: RuntimeSessionPurpose,
    val lifecycle: RuntimeLifecyclePolicy,
    val phase: TerminalSessionPhase,
    val backendId: String?,
    val processId: Int?,
    val processGroupId: Int?,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val exitStatus: Int? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val revision: Long = 0L,
)

interface RuntimeSessionHandle {
    val sessionId: RuntimeSessionId
    val snapshots: Flow<RuntimeSessionSnapshot>
    suspend fun attach(lastOutputSequence: Long = 0L): RuntimePtyHandle
    suspend fun detach()
    suspend fun cancel()
    suspend fun close()
}

interface RuntimeSessionManager {
    suspend fun create(request: RuntimeSessionRequest): RuntimeSessionHandle
    suspend fun restore(sessionId: RuntimeSessionId, clientId: RuntimeClientId): RuntimeSessionHandle
    suspend fun cancel(sessionId: RuntimeSessionId, clientId: RuntimeClientId)
    suspend fun inspect(sessionId: RuntimeSessionId): RuntimeSessionSnapshot?
    fun observeAll(): Flow<List<RuntimeSessionSnapshot>>
}
