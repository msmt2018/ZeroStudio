package com.zerostudio.idea.terminal.runtime.rootfs

import android.content.Context
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngine
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngineEvent
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngineResult
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentLogLevel
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentProgress
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.rerere.workspace.ProotShellRunner
import me.rerere.workspace.RootfsInstallStage
import me.rerere.workspace.RootfsInstaller
import me.rerere.workspace.WorkspaceManager

/**
 * Adapts the existing Workspace Rootfs installer to the runtime deployment port.
 *
 * The installer retains its resumable download, SHA256SUMS verification, safe
 * tar extraction, staging/rollback and distribution bootstrap behavior. Its
 * Workspace is rooted below files/LinuxSystem so the installed guest survives
 * the deployment process and can be reopened by TerminalSessionService.
 *
 * An exclusive Rootfs lease covers installation, activation and final integrity
 * verification. Session processes use shared leases for the lifetime of their
 * PRoot process trees, preventing replacement while a guest is running.
 */
class RootfsInstallationEngine(
    context: Context,
    private val integrityVerifier: RootfsIntegrityVerifier = RootfsIntegrityVerifier(),
) : DeploymentEngine {
    private val applicationContext = context.applicationContext
    private val linuxSystemDirectory = File(applicationContext.filesDir, "LinuxSystem")
    private val leaseManager = RootfsLeaseManager(linuxSystemDirectory)
    private val deploymentWorkspaceDirectory = File(linuxSystemDirectory, ".deployment-workspaces")
    private val workspaceManager = WorkspaceManager(
        baseDir = deploymentWorkspaceDirectory,
        shellRunner = ProotShellRunner(
            nativeLibraryDir = File(applicationContext.applicationInfo.nativeLibraryDir),
            prootExecutableName = "libproot.so",
            loaderName = "libloader.so",
        ),
        linuxRootProvider = { rootfsId, _ -> File(linuxSystemDirectory, rootfsId) },
    )
    private val installer = RootfsInstaller(workspaceManager)

    override suspend fun execute(
        request: DeploymentRequest,
        emit: suspend (DeploymentEngineEvent) -> Unit,
    ): DeploymentEngineResult = coroutineScope {
        validateRequest(request)
        val rootfsDirectory = workspaceManager.linuxDir(request.rootfsId).canonicalFile
        val requestedDirectory = request.installationDirectory.canonicalFile
        require(rootfsDirectory == requestedDirectory) {
            "Installation path must be the managed Rootfs path: ${rootfsDirectory.absolutePath}"
        }
        require(request.backendId.equals("proot", ignoreCase = true)) {
            "Only the verified PRoot deployment backend is currently supported"
        }

        val writeLease = withContext(Dispatchers.IO) {
            runInterruptible {
                leaseManager.acquireExclusive(request.rootfsId)
            }
        }
        try {
            emit(
                DeploymentEngineEvent.PhaseChanged(
                    DeploymentPhase.PREPARING,
                    "Preparing ${request.distribution} ${request.release} Rootfs",
                ),
            )

            val progressEvents = Channel<DeploymentEngineEvent>(Channel.UNLIMITED)
            var previousStage: RootfsInstallStage? = null
            val worker = async(Dispatchers.IO) {
                try {
                    runInterruptible {
                        installer.install(
                            root = request.rootfsId,
                            url = request.archiveUrl,
                            expectedSha256 = request.expectedSha256,
                        ) { progress ->
                            val stageChanged = previousStage != progress.stage
                            if (stageChanged && progress.stage == RootfsInstallStage.EXTRACTING &&
                                previousStage == RootfsInstallStage.DOWNLOADING
                            ) {
                                progressEvents.trySend(
                                    DeploymentEngineEvent.PhaseChanged(
                                        DeploymentPhase.VERIFYING_ARCHIVE,
                                        "Verifying Rootfs archive checksum",
                                    ),
                                )
                            }
                            if (stageChanged && progress.stage == RootfsInstallStage.INITIALIZING) {
                                progressEvents.trySend(
                                    DeploymentEngineEvent.PhaseChanged(
                                        DeploymentPhase.INSTALLING_ROOTFS,
                                        "Activating and preparing Rootfs filesystem",
                                    ),
                                )
                            }
                            if (stageChanged) {
                                val phase = when (progress.stage) {
                                    RootfsInstallStage.DOWNLOADING -> DeploymentPhase.DOWNLOADING_ROOTFS
                                    RootfsInstallStage.EXTRACTING -> DeploymentPhase.EXTRACTING_ROOTFS
                                    RootfsInstallStage.INITIALIZING -> DeploymentPhase.INITIALIZING_ENVIRONMENT
                                    RootfsInstallStage.INSTALLED -> DeploymentPhase.VERIFYING_ROOTFS
                                }
                                val message = when (progress.stage) {
                                    RootfsInstallStage.DOWNLOADING -> "Downloading Rootfs archive"
                                    RootfsInstallStage.EXTRACTING -> "Extracting Rootfs archive"
                                    RootfsInstallStage.INITIALIZING -> progress.currentEntry
                                        ?: "Initializing Linux environment"
                                    RootfsInstallStage.INSTALLED -> "Rootfs installation completed; verifying guest layout"
                                }
                                progressEvents.trySend(
                                    DeploymentEngineEvent.PhaseChanged(phase, message),
                                )
                                previousStage = progress.stage
                            }

                            val shouldPublishProgress = progress.stage != RootfsInstallStage.EXTRACTING ||
                                progress.entriesExtracted == 1 || progress.entriesExtracted % 32 == 0
                            if (shouldPublishProgress) {
                                val deploymentProgress = when (progress.stage) {
                                    RootfsInstallStage.DOWNLOADING -> DeploymentProgress(
                                        completedBytes = progress.bytesRead,
                                        totalBytes = progress.totalBytes,
                                    )
                                    RootfsInstallStage.EXTRACTING -> DeploymentProgress(
                                        completedSteps = progress.entriesExtracted,
                                    )
                                    RootfsInstallStage.INITIALIZING -> DeploymentProgress(
                                        completedSteps = progress.entriesExtracted,
                                    )
                                    RootfsInstallStage.INSTALLED -> DeploymentProgress(
                                        completedSteps = 1,
                                        totalSteps = 1,
                                    )
                                }
                                progressEvents.trySend(
                                    DeploymentEngineEvent.ProgressChanged(
                                        progress = deploymentProgress,
                                        message = when (progress.stage) {
                                            RootfsInstallStage.DOWNLOADING -> {
                                                val total = progress.totalBytes?.let { " / $it bytes" }.orEmpty()
                                                "Downloaded ${progress.bytesRead}$total"
                                            }
                                            RootfsInstallStage.EXTRACTING -> progress.currentEntry
                                                ?: "Extracted ${progress.entriesExtracted} entries"
                                            RootfsInstallStage.INITIALIZING -> "Initializing Linux environment"
                                            RootfsInstallStage.INSTALLED -> "Rootfs installation ready for final verification"
                                        },
                                    ),
                                )
                            }
                        }
                    }
                } finally {
                    progressEvents.close()
                }
            }

            try {
                for (event in progressEvents) {
                    emit(event)
                }
                worker.await()
            } catch (error: Throwable) {
                worker.cancel()
                throw error
            }

            val installedDirectory = workspaceManager.linuxDir(request.rootfsId).canonicalFile
            integrityVerifier.verify(installedDirectory, request)
            emit(
                DeploymentEngineEvent.Log(
                    DeploymentLogLevel.INFO,
                    "Verified ${request.distribution} ${request.release} (${request.architecture}) Rootfs",
                ),
            )
            DeploymentEngineResult.Installed(
                rootfsPath = installedDirectory.absolutePath,
                verified = true,
            )
        } finally {
            writeLease.close()
        }
    }

    private fun validateRequest(request: DeploymentRequest) {
        require(request.rootfsId.matches(Regex("[A-Za-z0-9._-]+"))) {
            "Rootfs id contains unsupported characters"
        }
        require(request.archiveUrl.startsWith("https://")) {
            "Rootfs archive must be downloaded over HTTPS"
        }
        require(request.expectedSha256 == null ||
            request.expectedSha256.matches(Regex("[a-fA-F0-9]{64}"))) {
            "Rootfs SHA-256 digest is malformed"
        }
        check(linuxSystemDirectory.isDirectory || linuxSystemDirectory.mkdirs()) {
            "Unable to create managed LinuxSystem directory"
        }
    }
}
