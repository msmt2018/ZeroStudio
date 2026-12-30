package com.zerostudio.idea.terminal.runtime.deployment

import com.zerostudio.idea.terminal.runtime.rootfs.InstalledRootfs
import com.zerostudio.idea.terminal.runtime.rootfs.RootfsInstallStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import java.io.File

/**
 * Serializes deployment execution and commits every externally visible state change.
 *
 * The coordinator is process-local and must be owned by DeploymentService. The
 * service supplies the actual engine and the registry callback; neither UI nor
 * Activity code is allowed to own this coordinator.
 */
class DeploymentCoordinator(
    private val engine: DeploymentEngine,
    private val taskStore: DeploymentTaskStore,
    private val registerInstalledRootfs: (InstalledRootfs) -> Unit,
    private val clock: () -> Long = System::currentTimeMillis,
    private val onLog: (DeploymentLogEvent) -> Unit = {},
    initialSnapshot: DeploymentSnapshot = taskStore.read(),
) {
    private val executionMutex = Mutex()
    private val stateMachine = DeploymentStateMachine(clock, initialSnapshot)
    private var logSequence = 0L

    suspend fun execute(request: DeploymentRequest): DeploymentSnapshot =
        executeInternal(request, resumeExisting = false)

    suspend fun resume(request: DeploymentRequest): DeploymentSnapshot =
        executeInternal(request, resumeExisting = true)

    private suspend fun executeInternal(
        request: DeploymentRequest,
        resumeExisting: Boolean,
    ): DeploymentSnapshot {
        if (!executionMutex.tryLock()) {
            return stateMachine.snapshot.value
        }
        try {
            if (!resumeExisting && stateMachine.snapshot.value.isActive) {
                return stateMachine.snapshot.value
            }
            if (!resumeExisting) {
                taskStore.writeRequest(request)
            }
            val initial = if (resumeExisting) {
                stateMachine.resume(request.taskId)
            } else {
                when (val started = stateMachine.begin(request.taskId)) {
                    is DeploymentStartResult.Started -> started.snapshot
                    is DeploymentStartResult.AlreadyRunning -> return started.snapshot
                }
            }
            taskStore.write(initial)
            emitLog(initial, DeploymentLogLevel.INFO, "Deployment task accepted")

            try {
                val result = engine.execute(request) { event ->
                    when (event) {
                        is DeploymentEngineEvent.PhaseChanged -> {
                            require(event.phase in DeploymentSnapshot.ACTIVE_PHASES) {
                                "DeploymentEngine must not emit IDLE or terminal phases"
                            }
                            val updated = stateMachine.transition(
                                taskId = request.taskId,
                                phase = event.phase,
                                message = event.message,
                            )
                            taskStore.write(updated)
                            emitLog(updated, DeploymentLogLevel.INFO, event.message)
                        }

                        is DeploymentEngineEvent.ProgressChanged -> {
                            val previousMessage = stateMachine.snapshot.value.message
                            val updated = stateMachine.updateProgress(
                                taskId = request.taskId,
                                progress = event.progress,
                                message = event.message,
                            )
                            taskStore.write(updated)
                            // A stage transition already logged its message. Do not
                            // persist the identical message again as a progress event.
                            event.message
                                ?.takeIf { it != previousMessage }
                                ?.let { emitLog(updated, DeploymentLogLevel.INFO, it) }
                        }

                        is DeploymentEngineEvent.Log -> {
                            emitLog(stateMachine.snapshot.value, event.level, event.message)
                        }
                    }
                }

                when (result) {
                    is DeploymentEngineResult.Installed -> {
                        check(result.verified) {
                            "Deployment engine returned an unverified Rootfs"
                        }
                        val rootfsDirectory = File(result.rootfsPath).canonicalFile
                        check(rootfsDirectory.isDirectory) {
                            "Deployment engine returned a missing Rootfs directory"
                        }
                        val current = stateMachine.snapshot.value
                        if (current.phase.ordinal < DeploymentPhase.REGISTERING_ROOTFS.ordinal) {
                            val registering = stateMachine.transition(
                                request.taskId,
                                DeploymentPhase.REGISTERING_ROOTFS,
                                "Registering verified Rootfs",
                            )
                            taskStore.write(registering)
                        }
                        registerInstalledRootfs(
                            InstalledRootfs(
                                rootfsId = request.rootfsId,
                                distribution = request.distribution,
                                release = request.release,
                                architecture = request.architecture,
                                absolutePath = rootfsDirectory.absolutePath,
                                backendId = request.backendId,
                                status = RootfsInstallStatus.INSTALLED,
                                verified = true,
                                installedAtEpochMillis = clock(),
                            ),
                        )
                        stateMachine.complete(request.taskId).also {
                            taskStore.write(it)
                            emitLog(it, DeploymentLogLevel.INFO, it.message)
                            runCatching { taskStore.clearRequest() }
                        }
                    }

                    is DeploymentEngineResult.Rejected -> {
                        stateMachine.fail(
                            request.taskId,
                            result.errorCode,
                            result.message,
                        ).also {
                            taskStore.write(it)
                            emitLog(it, DeploymentLogLevel.ERROR, result.message)
                            runCatching { taskStore.clearRequest() }
                        }
                    }
                }
                return stateMachine.snapshot.value
            } catch (cancelled: CancellationException) {
                val current = stateMachine.snapshot.value
                if (current.isActive && current.taskId == request.taskId) {
                    stateMachine.cancel(request.taskId).also(taskStore::write)
                    runCatching { taskStore.clearRequest() }
                }
                throw cancelled
            } catch (error: Throwable) {
                val current = stateMachine.snapshot.value
                if (current.isActive && current.taskId == request.taskId) {
                    val failed = stateMachine.fail(
                        request.taskId,
                        error.javaClass.simpleName.ifBlank { "DEPLOYMENT_FAILED" },
                        error.message ?: "Deployment failed",
                    )
                    taskStore.write(failed)
                    emitLog(failed, DeploymentLogLevel.ERROR, failed.errorMessage.orEmpty())
                    runCatching { taskStore.clearRequest() }
                }
                throw error
            }
        } finally {
            executionMutex.unlock()
        }
    }

    fun snapshot(): DeploymentSnapshot = stateMachine.snapshot.value

    private fun emitLog(
        snapshot: DeploymentSnapshot,
        level: DeploymentLogLevel,
        message: String,
    ) {
        val taskId = snapshot.taskId ?: return
        onLog(
            DeploymentLogEvent(
                taskId = taskId,
                sequence = ++logSequence,
                timestampEpochMillis = clock(),
                phase = snapshot.phase,
                level = level,
                message = message,
            ),
        )
    }
}
