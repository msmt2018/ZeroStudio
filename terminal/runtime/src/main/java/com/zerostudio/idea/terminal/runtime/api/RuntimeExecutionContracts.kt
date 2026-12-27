package com.zerostudio.idea.terminal.runtime.api

import kotlinx.coroutines.flow.Flow

enum class RuntimeOutputStream { STDOUT, STDERR, PTY }
enum class RuntimeExecutionPhase { QUEUED, STARTING, RUNNING, SUCCEEDED, FAILED, CANCELLED, TIMED_OUT }

data class RuntimeResourcePolicy(
    val maxConcurrentProcesses: Int = 1,
    val maxOutputBytes: Long = 8L * 1024L * 1024L,
    val maxExecutionDurationMillis: Long = 15L * 60L * 1000L,
    val maxMemoryBytes: Long? = null,
    val cpuTimeLimitMillis: Long? = null,
    val killProcessTreeOnCancellation: Boolean = true,
) {
    init {
        require(maxConcurrentProcesses in 1..64)
        require(maxOutputBytes in 1L..(1024L * 1024L * 1024L))
        require(maxExecutionDurationMillis in 1L..(24L * 60L * 60L * 1000L))
        require(maxMemoryBytes == null || maxMemoryBytes > 0L)
        require(cpuTimeLimitMillis == null || cpuTimeLimitMillis > 0L)
    }
}

data class RuntimeCommandRequest(
    val rootfsId: RootfsId,
    val executable: String,
    val commandId: RuntimeCommandId? = null,
    val clientId: RuntimeClientId? = null,
    val backendAuthorizationToken: String? = null,
    /** Explicit UI consent only; the Runtime service must still verify root authorization. */
    val rootAccessConfirmed: Boolean = false,
    val arguments: List<String> = emptyList(),
    val workingDirectory: String = "/",
    val environment: Map<String, String> = emptyMap(),
    val environmentInherit: Boolean = true,
    val stdin: ByteArray? = null,
    val timeoutMillis: Long? = null,
    val outputQuotaBytes: Long? = null,
    val resourcePolicy: RuntimeResourcePolicy = RuntimeResourcePolicy(),
    val lifecycle: RuntimeLifecyclePolicy = RuntimeLifecyclePolicy.Task,
    val backendId: String? = null,
    val backendAuthorizationToken: String? = null,
    val labels: Map<String, String> = emptyMap(),
) {
    init {
        require(executable.isNotBlank() && '\u0000' !in executable)
        require(arguments.size <= 4096 && arguments.none { '\u0000' in it })
        require(workingDirectory.startsWith("/") && '\u0000' !in workingDirectory)
        require(environment.size <= 512)
        require(environment.all { (key, value) ->
            key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value
        })
        require(timeoutMillis == null || timeoutMillis > 0L)
        require(outputQuotaBytes == null || outputQuotaBytes > 0L)
        require(labels.size <= 64)
    }
}

data class RuntimeOutputEvent(
    val commandId: RuntimeCommandId,
    val sequence: Long,
    val stream: RuntimeOutputStream,
    val bytes: ByteArray,
    val timestampEpochMillis: Long,
) {
    init { require(sequence >= 0L) }
}

data class RuntimeCommandResult(
    val commandId: RuntimeCommandId,
    val phase: RuntimeExecutionPhase,
    val exitStatus: Int?,
    val startedAtEpochMillis: Long?,
    val completedAtEpochMillis: Long,
    val stdoutBytes: Long,
    val stderrBytes: Long,
    val outputTruncated: Boolean,
    val errorCode: String? = null,
    val errorMessage: String? = null,
) {
    init {
        require(stdoutBytes >= 0L && stderrBytes >= 0L)
        require(phase in setOf(
            RuntimeExecutionPhase.SUCCEEDED,
            RuntimeExecutionPhase.FAILED,
            RuntimeExecutionPhase.CANCELLED,
            RuntimeExecutionPhase.TIMED_OUT,
        ))
    }
}

interface RuntimeCommandHandle {
    val commandId: RuntimeCommandId
    val output: Flow<RuntimeOutputEvent>
    val result: Flow<RuntimeCommandResult>
    suspend fun cancel()
}

interface RuntimeCommandExecutor {
    suspend fun execute(request: RuntimeCommandRequest): RuntimeCommandHandle
    suspend fun cancel(commandId: RuntimeCommandId)
    fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent>
    fun observeResult(commandId: RuntimeCommandId): Flow<RuntimeCommandResult>
}
