package com.zerostudio.idea.terminal.runtime.deployment

import java.io.File

/**
 * Execution port for the complete Rootfs deployment pipeline.
 *
 * Implementations own their temporary files and must close streams and response
 * bodies before returning. The service owns the engine invocation Job and
 * cancels it when the user explicitly cancels deployment or the service shuts
 * down. Implementations must propagate CancellationException unchanged.
 */
interface DeploymentEngine {
    suspend fun execute(
        request: DeploymentRequest,
        emit: suspend (DeploymentEngineEvent) -> Unit,
    ): DeploymentEngineResult
}

data class DeploymentRequest(
    val taskId: String,
    val rootfsId: String,
    val distribution: String,
    val release: String,
    val architecture: String,
    val archiveUrl: String,
    val expectedSha256: String?,
    val checksumUrl: String? = null,
    val installationDirectory: File,
    val backendId: String,
    val rootAccessConfirmed: Boolean = false,
) {
    init {
        require(taskId.isNotBlank())
        require(rootfsId.isNotBlank())
        require(distribution.isNotBlank())
        require(architecture.isNotBlank())
        require(archiveUrl.startsWith("https://") || archiveUrl.startsWith("file://")) {
            "Rootfs archive URL must use HTTPS or an explicitly local file URL"
        }
        require(expectedSha256 == null || expectedSha256.matches(Regex("^[a-fA-F0-9]{64}$")))
        require(checksumUrl == null || checksumUrl.startsWith("https://", ignoreCase = true))
        require(installationDirectory.isAbsolute)
        require(backendId.isNotBlank())
    }
}

sealed interface DeploymentEngineEvent {
    data class PhaseChanged(
        val phase: DeploymentPhase,
        val message: String,
    ) : DeploymentEngineEvent

    data class ProgressChanged(
        val progress: DeploymentProgress,
        val message: String? = null,
    ) : DeploymentEngineEvent

    data class Log(
        val level: DeploymentLogLevel,
        val message: String,
    ) : DeploymentEngineEvent
}

sealed interface DeploymentEngineResult {
    data class Installed(
        val rootfsPath: String,
        val verified: Boolean,
    ) : DeploymentEngineResult

    data class Rejected(
        val errorCode: String,
        val message: String,
    ) : DeploymentEngineResult
}
