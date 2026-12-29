package com.zerostudio.idea.terminal.runtime.rootfs

import android.content.Context
import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendPaths
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngine
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngineEvent
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentEngineResult
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentLogLevel
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentPhase
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentProgress
import com.zerostudio.idea.terminal.runtime.deployment.DeploymentRequest
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

/**
 * Owns the complete Rootfs deployment pipeline inside terminal:runtime.
 *
 * Archive download/resume, checksum verification, safe tar extraction,
 * transactional activation, filesystem patching, distro bootstrap and final
 * integrity verification are runtime-owned. Bootstrap commands are launched
 * through the selected PRoot, PRORoot or explicitly authorized Chroot backend.
 *
 * An exclusive Rootfs lease covers installation, activation and final integrity
 * verification. Session processes use shared leases for their complete process
 * lifetimes, preventing replacement while a guest is running.
 */
class RootfsInstallationEngine(
    context: Context,
    private val integrityVerifier: RootfsIntegrityVerifier = RootfsIntegrityVerifier(),
) : DeploymentEngine {
    private val applicationContext = context.applicationContext
    private val linuxSystemDirectory = File(applicationContext.filesDir, "LinuxSystem")
    private val leaseManager = RootfsLeaseManager(linuxSystemDirectory)
    private val deploymentWorkspaceDirectory = File(linuxSystemDirectory, ".deployment-workspaces")
    private val bootstrapCoordinator = RuntimeRootfsBootstrapCoordinator(applicationContext)
    private val installer = RuntimeRootfsArchiveInstaller(
        rootfsBaseDirectory = linuxSystemDirectory,
        deploymentWorkspaceDirectory = deploymentWorkspaceDirectory,
        initializeRootfs = { rootfsId, rootfsDirectory, backendId, architecture, rootAccessConfirmed, onProgress ->
            bootstrapCoordinator.initialize(
                rootfsId = rootfsId,
                rootfsDirectory = rootfsDirectory,
                backendId = backendId,
                architecture = architecture,
                rootAccessConfirmed = rootAccessConfirmed,
                onProgress = onProgress,
            )
        },
    )

    override suspend fun execute(
        request: DeploymentRequest,
        emit: suspend (DeploymentEngineEvent) -> Unit,
    ): DeploymentEngineResult = coroutineScope {
        validateRequest(request)

        val orphanedChrootMarkers = File(applicationContext.filesDir, TerminalBackendPaths.CHROOT_NAMESPACE_MARKERS)
            .listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.endsWith(".mntns") }
        check(orphanedChrootMarkers.isEmpty()) {
            "Rootfs installation is blocked by an orphaned Chroot mount namespace. Start Chroot and confirm root access to recover it first."
        }

        val canonicalLinuxSystemDirectory = linuxSystemDirectory.canonicalFile
        val rootfsDirectory = File(canonicalLinuxSystemDirectory, request.rootfsId).canonicalFile
        require(rootfsDirectory.path.startsWith(canonicalLinuxSystemDirectory.path + File.separator)) {
            "Managed Rootfs path resolves outside LinuxSystem"
        }
        val requestedDirectory = request.installationDirectory.canonicalFile
        require(rootfsDirectory == requestedDirectory) {
            "Installation path must be the managed Rootfs path: ${rootfsDirectory.absolutePath}"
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

            installer.recoverInterruptedActivation(
                root = request.rootfsId,
                linuxDirectory = rootfsDirectory,
            )
            val readyMarkers = listOf(
                RuntimeRootfsBootstrapCoordinator.READY_MARKER,
                ".zerostudio-apt-bootstrap-ready",
            ).map { File(rootfsDirectory, it) }
            if (rootfsDirectory.isDirectory && readyMarkers.any { it.isFile }) {
                // Migrate idempotent host/runtime integration files for Rootfs
                // installations created by the legacy init-glibc-host workflow
                // before accepting their readiness marker as a recovered install.
                installer.patchExistingRootfs(rootfsDirectory)
                val recovered = try {
                    integrityVerifier.verify(rootfsDirectory, request)
                } catch (_: Exception) {
                    null
                }
                if (recovered != null) {
                    runCatching {
                        installer.cleanupCachedArchive(
                            root = request.rootfsId,
                            archiveUrl = request.archiveUrl,
                            checksumUrl = request.checksumUrl,
                        )
                    }
                    emit(
                        DeploymentEngineEvent.PhaseChanged(
                            DeploymentPhase.VERIFYING_ROOTFS,
                            "Recovering an already initialized Rootfs after an interrupted registration",
                        ),
                    )
                    emit(
                        DeploymentEngineEvent.PhaseChanged(
                            DeploymentPhase.REGISTERING_ROOTFS,
                            "Re-registering the verified Rootfs without downloading its archive again",
                        ),
                    )
                    emit(
                        DeploymentEngineEvent.Log(
                            DeploymentLogLevel.INFO,
                            "Recovered initialized Rootfs from disk; archive download and extraction were skipped",
                        ),
                    )
                    return@coroutineScope DeploymentEngineResult.Installed(
                        rootfsPath = rootfsDirectory.absolutePath,
                        verified = true,
                    )
                }
            }

            bootstrapCoordinator.preflight(request.backendId, request.rootAccessConfirmed)

            emit(
                DeploymentEngineEvent.PhaseChanged(
                    DeploymentPhase.DOWNLOADING_ROOTFS,
                    "Downloading Rootfs archive",
                ),
            )

            val progressEvents = Channel<DeploymentEngineEvent>(Channel.BUFFERED)
            val worker = async(Dispatchers.IO) {
                var previousStage: RuntimeRootfsInstallStage? = RuntimeRootfsInstallStage.DOWNLOADING
                var lastProgressAtNanos = 0L
                var lastProgressBytes = 0L
                try {
                    runInterruptible {
                        installer.install(
                            root = request.rootfsId,
                            url = request.archiveUrl,
                            checksumUrl = request.checksumUrl,
                            onProgress = { progress ->
                                val stageChanged = previousStage != progress.stage
                                if (stageChanged) {
                                    if (progress.stage == RuntimeRootfsInstallStage.INITIALIZING) {
                                        kotlinx.coroutines.runBlocking {
                                            progressEvents.send(
                                                DeploymentEngineEvent.PhaseChanged(
                                                    DeploymentPhase.INSTALLING_ROOTFS,
                                                    "Activating and preparing Rootfs filesystem",
                                                ),
                                            )
                                        }
                                    }
                                    val phase = when (progress.stage) {
                                        RuntimeRootfsInstallStage.DOWNLOADING -> DeploymentPhase.DOWNLOADING_ROOTFS
                                        RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM -> DeploymentPhase.DOWNLOADING_CHECKSUM
                                        RuntimeRootfsInstallStage.VERIFYING -> DeploymentPhase.VERIFYING_ARCHIVE
                                        RuntimeRootfsInstallStage.EXTRACTING -> DeploymentPhase.EXTRACTING_ROOTFS
                                        RuntimeRootfsInstallStage.INITIALIZING -> DeploymentPhase.INITIALIZING_ENVIRONMENT
                                        RuntimeRootfsInstallStage.INSTALLED -> DeploymentPhase.VERIFYING_ROOTFS
                                    }
                                    val message = progress.message ?: when (progress.stage) {
                                        RuntimeRootfsInstallStage.DOWNLOADING -> "Downloading Rootfs archive"
                                        RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM -> "Downloading optional SHA256SUMS"
                                        RuntimeRootfsInstallStage.VERIFYING -> "Verifying Rootfs archive"
                                        RuntimeRootfsInstallStage.EXTRACTING -> "Extracting Rootfs archive"
                                        RuntimeRootfsInstallStage.INITIALIZING -> progress.currentEntry
                                            ?: "Initializing Linux environment"
                                        RuntimeRootfsInstallStage.INSTALLED ->
                                            "Rootfs installation completed; verifying guest layout"
                                    }
                                    // Phase changes are state transitions, not telemetry. Apply
                                    // backpressure instead of dropping one when progress fills the
                                    // bounded queue. ProgressChanged events remain best-effort.
                                    kotlinx.coroutines.runBlocking {
                                        progressEvents.send(DeploymentEngineEvent.PhaseChanged(phase, message))
                                    }
                                    previousStage = progress.stage
                                }

                                val nowNanos = System.nanoTime()
                                val elapsedNanos = nowNanos - lastProgressAtNanos
                                val downloadedBytes = progress.bytesRead
                                val shouldPublishProgress = stageChanged || when (progress.stage) {
                                    RuntimeRootfsInstallStage.DOWNLOADING,
                                    RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM -> {
                                        val byteDelta = (downloadedBytes - lastProgressBytes).coerceAtLeast(0L)
                                        byteDelta >= DOWNLOAD_PROGRESS_BYTE_INTERVAL ||
                                            elapsedNanos >= DOWNLOAD_PROGRESS_TIME_INTERVAL_NANOS
                                    }
                                    RuntimeRootfsInstallStage.EXTRACTING ->
                                        progress.entriesExtracted == 1 ||
                                            progress.entriesExtracted % EXTRACTION_PROGRESS_ENTRY_INTERVAL == 0 ||
                                            elapsedNanos >= EXTRACTION_PROGRESS_TIME_INTERVAL_NANOS
                                    RuntimeRootfsInstallStage.INITIALIZING ->
                                        elapsedNanos >= INITIALIZATION_PROGRESS_TIME_INTERVAL_NANOS
                                    RuntimeRootfsInstallStage.VERIFYING,
                                    RuntimeRootfsInstallStage.INSTALLED -> false
                                }
                                if (shouldPublishProgress) {
                                    lastProgressAtNanos = nowNanos
                                    if (
                                        progress.stage == RuntimeRootfsInstallStage.DOWNLOADING ||
                                        progress.stage == RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM
                                    ) {
                                        lastProgressBytes = downloadedBytes
                                    }
                                    val deploymentProgress = when (progress.stage) {
                                        RuntimeRootfsInstallStage.DOWNLOADING,
                                        RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM -> DeploymentProgress(
                                            completedBytes = progress.bytesRead,
                                            totalBytes = progress.totalBytes,
                                        )
                                        RuntimeRootfsInstallStage.EXTRACTING -> DeploymentProgress(
                                            completedSteps = progress.entriesExtracted,
                                        )
                                        RuntimeRootfsInstallStage.VERIFYING,
                                        RuntimeRootfsInstallStage.INITIALIZING,
                                        RuntimeRootfsInstallStage.INSTALLED -> DeploymentProgress()
                                    }
                                    val message = progress.message ?: when (progress.stage) {
                                        RuntimeRootfsInstallStage.DOWNLOADING -> {
                                            val total = progress.totalBytes?.let { " / $it bytes" }.orEmpty()
                                            "Downloaded ${progress.bytesRead}$total"
                                        }
                                        RuntimeRootfsInstallStage.DOWNLOADING_CHECKSUM ->
                                            "Downloaded ${progress.bytesRead} checksum bytes"
                                        RuntimeRootfsInstallStage.VERIFYING -> "Verifying Rootfs archive"
                                        RuntimeRootfsInstallStage.EXTRACTING -> progress.currentEntry
                                            ?: "Extracted ${progress.entriesExtracted} entries"
                                        RuntimeRootfsInstallStage.INITIALIZING ->
                                            progress.currentEntry ?: "Initializing Linux environment"
                                        RuntimeRootfsInstallStage.INSTALLED ->
                                            "Rootfs layout prepared; running final integrity verification"
                                    }
                                    progressEvents.trySend(
                                        DeploymentEngineEvent.ProgressChanged(
                                            progress = deploymentProgress,
                                            message = message,
                                        ),
                                    )
                                }
                            },
                            expectedSha256 = request.expectedSha256,
                            backendId = request.backendId,
                            architecture = request.architecture,
                            rootAccessConfirmed = request.rootAccessConfirmed,
                            verifyRootfs = { rootfs -> integrityVerifier.verify(rootfs, request) },
                        )
                    }
                } catch (interrupted: InterruptedException) {
                    // The Runtime archive installer checks the worker interrupt flag in
                    // download/extraction loops. Translate that signal back to coroutine
                    // cancellation instead of persisting it as an installation failure.
                    currentCoroutineContext().ensureActive()
                    throw interrupted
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
                withContext(NonCancellable) {
                    worker.cancelAndJoin()
                }
                throw error
            }

            val installedDirectory = File(linuxSystemDirectory, request.rootfsId).canonicalFile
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
        require(request.rootfsId.matches(Regex("[A-Za-z0-9._-]{1,128}"))) {
            "Rootfs id contains unsupported characters"
        }
        require(request.archiveUrl.startsWith("https://", ignoreCase = true)) { "Rootfs archive URL must use HTTPS" }
        require(
            request.expectedSha256 == null ||
                request.expectedSha256.matches(Regex("[a-fA-F0-9]{64}")),
        ) {
            "Rootfs SHA-256 digest is malformed"
        }
        require(request.checksumUrl == null || request.checksumUrl.startsWith("https://", ignoreCase = true)) {
            "Rootfs checksum URL must use HTTPS"
        }
        require(request.backendId.lowercase() in SUPPORTED_SESSION_BACKENDS) {
            "Unsupported Rootfs session backend: ${request.backendId}"
        }
        check(linuxSystemDirectory.isDirectory || linuxSystemDirectory.mkdirs()) {
            "Unable to create managed LinuxSystem directory"
        }
    }
    
    private companion object {
        const val DOWNLOAD_PROGRESS_BYTE_INTERVAL = 1024L * 1024L
        const val DOWNLOAD_PROGRESS_TIME_INTERVAL_NANOS = 250_000_000L
        const val EXTRACTION_PROGRESS_ENTRY_INTERVAL = 128
        const val EXTRACTION_PROGRESS_TIME_INTERVAL_NANOS = 500_000_000L
        const val INITIALIZATION_PROGRESS_TIME_INTERVAL_NANOS = 1_000_000_000L

        val SUPPORTED_SESSION_BACKENDS = setOf("proot", "proroot", "chroot")
    }
}
