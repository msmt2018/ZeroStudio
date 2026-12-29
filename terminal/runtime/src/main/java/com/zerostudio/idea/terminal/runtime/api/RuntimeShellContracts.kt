package com.zerostudio.idea.terminal.runtime.api

import kotlinx.coroutines.flow.Flow

data class RuntimeShellCapabilities(
    val interactivePty: Boolean,
    val nonInteractiveExecution: Boolean,
    val stdout: Boolean,
    val stderr: Boolean,
    val stdin: Boolean,
    val resize: Boolean,
    val signals: Set<RuntimeSignal>,
    val supportedBackends: Set<String>,
    val supportsDetachedSessions: Boolean,
    val supportsSessionRestore: Boolean,
)

data class InteractiveShellRequest(
    val rootfsId: RootfsId,
    val backendId: String? = null,
    val shellExecutable: String = "/bin/sh",
    val workingDirectory: String = "/",
    val environment: Map<String, String> = emptyMap(),
    val rows: Int = 24,
    val columns: Int = 80,
    val purpose: RuntimeSessionPurpose = RuntimeSessionPurpose.INTERACTIVE,
    val lifecycle: RuntimeLifecyclePolicy = RuntimeLifecyclePolicy.Attached,
    val resourcePolicy: RuntimeResourcePolicy = RuntimeResourcePolicy(),
    val labels: Map<String, String> = emptyMap(),
) {
    init {
        require(shellExecutable.startsWith("/") && '\u0000' !in shellExecutable)
        require(workingDirectory.startsWith("/") && '\u0000' !in workingDirectory)
        require(rows in 2..300 && columns in 2..500)
        require(environment.size <= 512)
        require(environment.all { (key, value) ->
            key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) && '\u0000' !in value
        })
    }
}

interface RuntimeShellService {
    suspend fun openInteractive(request: InteractiveShellRequest): RuntimeSessionHandle
    suspend fun executeCommand(request: RuntimeCommandRequest): RuntimeCommandHandle
    suspend fun capabilities(rootfsId: RootfsId? = null): RuntimeShellCapabilities
    fun observeOutput(commandId: RuntimeCommandId): Flow<RuntimeOutputEvent>
}
