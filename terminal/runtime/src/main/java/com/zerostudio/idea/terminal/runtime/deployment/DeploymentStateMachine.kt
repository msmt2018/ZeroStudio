package com.zerostudio.idea.terminal.runtime.deployment

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-local deployment state authority.
 *
 * Every externally visible transition is validated against the deployment
 * graph. The service and durable store are layered above this class.
 */
class DeploymentStateMachine(
    private val clock: () -> Long = System::currentTimeMillis,
    initialSnapshot: DeploymentSnapshot = DeploymentSnapshot(),
) {
    private val lock = Any()
    private val mutableSnapshot = MutableStateFlow(initialSnapshot)
    val snapshot: StateFlow<DeploymentSnapshot> = mutableSnapshot.asStateFlow()

    fun begin(taskId: String = newDeploymentTaskId()): DeploymentStartResult =
        synchronized(lock) {
            require(taskId.isNotBlank()) { "Deployment task id must not be blank" }
            val current = mutableSnapshot.value
            if (current.isActive) {
                return@synchronized DeploymentStartResult.AlreadyRunning(current)
            }

            val now = clock()
            val next = DeploymentSnapshot(
                taskId = taskId,
                revision = current.revision + 1L,
                phase = DeploymentPhase.PREPARING,
                message = "Preparing deployment",
                startedAtEpochMillis = now,
                updatedAtEpochMillis = now,
            )
            mutableSnapshot.value = next
            DeploymentStartResult.Started(next)
        }


    /**
     * Re-enters an interrupted active task after its owning service process died.
     * The task identity and original start time remain stable; phase progress is
     * reset because the engine must inspect disk state before deciding what to reuse.
     */
    fun resume(taskId: String): DeploymentSnapshot = synchronized(lock) {
        val current = requireCurrentTask(taskId)
        require(current.isActive) { "Only an active deployment can be resumed: ${current.phase}" }
        current.copy(
            revision = current.revision + 1L,
            phase = DeploymentPhase.PREPARING,
            progress = null,
            message = "Resuming interrupted deployment",
            errorCode = null,
            errorMessage = null,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun transition(
        taskId: String,
        phase: DeploymentPhase,
        message: String,
        progress: DeploymentProgress? = null,
    ): DeploymentSnapshot = synchronized(lock) {
        val current = requireCurrentTask(taskId)
        require(current.isActive) { "Cannot transition a terminal deployment: ${current.phase}" }
        require(phase in DeploymentSnapshot.ACTIVE_PHASES) {
            "Terminal phases must be entered through complete(), fail() or cancel()"
        }
        require(phase in ALLOWED_TRANSITIONS.getValue(current.phase)) {
            "Illegal deployment phase transition: ${current.phase} -> $phase"
        }

        current.copy(
            revision = current.revision + 1L,
            phase = phase,
            progress = progress,
            message = message,
            errorCode = null,
            errorMessage = null,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun updateProgress(
        taskId: String,
        progress: DeploymentProgress,
        message: String? = null,
    ): DeploymentSnapshot = synchronized(lock) {
        val current = requireCurrentTask(taskId)
        require(current.isActive) { "Cannot update progress for a terminal deployment" }
        current.copy(
            revision = current.revision + 1L,
            progress = progress,
            message = message ?: current.message,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun complete(taskId: String, message: String = "Deployment completed"): DeploymentSnapshot =
        finish(taskId, DeploymentPhase.COMPLETED, message, null, null)

    fun fail(
        taskId: String,
        errorCode: String,
        errorMessage: String,
    ): DeploymentSnapshot {
        require(errorCode.isNotBlank()) { "Deployment error code must not be blank" }
        return finish(
            taskId = taskId,
            phase = DeploymentPhase.FAILED,
            message = errorMessage,
            errorCode = errorCode,
            errorMessage = errorMessage,
        )
    }

    fun cancel(taskId: String, message: String = "Deployment cancelled"): DeploymentSnapshot =
        finish(taskId, DeploymentPhase.CANCELLED, message, null, null)

    fun reset(): DeploymentSnapshot = synchronized(lock) {
        val current = mutableSnapshot.value
        require(!current.isActive) { "An active deployment cannot be reset" }
        DeploymentSnapshot(
            revision = current.revision + 1L,
            phase = DeploymentPhase.IDLE,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    private fun finish(
        taskId: String,
        phase: DeploymentPhase,
        message: String,
        errorCode: String?,
        errorMessage: String?,
    ): DeploymentSnapshot = synchronized(lock) {
        val current = requireCurrentTask(taskId)
        require(current.isActive) { "Deployment is already terminal: ${current.phase}" }
        current.copy(
            revision = current.revision + 1L,
            phase = phase,
            progress = if (phase == DeploymentPhase.COMPLETED) {
                current.progress ?: DeploymentProgress(completedSteps = 1, totalSteps = 1)
            } else {
                current.progress
            },
            message = message,
            errorCode = errorCode,
            errorMessage = errorMessage,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    private fun requireCurrentTask(taskId: String): DeploymentSnapshot {
        val current = mutableSnapshot.value
        require(current.taskId == taskId) {
            "Deployment task mismatch: expected ${current.taskId}, received $taskId"
        }
        return current
    }

    private companion object {
        val ALLOWED_TRANSITIONS = mapOf(
            DeploymentPhase.IDLE to emptySet(),
            DeploymentPhase.PREPARING to setOf(
                DeploymentPhase.PREPARING,
                DeploymentPhase.DOWNLOADING_ROOTFS,
                DeploymentPhase.VERIFYING_ROOTFS,
            ),
            DeploymentPhase.DOWNLOADING_ROOTFS to setOf(
                DeploymentPhase.DOWNLOADING_ROOTFS,
                DeploymentPhase.DOWNLOADING_CHECKSUM,
                DeploymentPhase.VERIFYING_ARCHIVE,
            ),
            DeploymentPhase.DOWNLOADING_CHECKSUM to setOf(
                DeploymentPhase.DOWNLOADING_CHECKSUM,
                DeploymentPhase.VERIFYING_ARCHIVE,
            ),
            DeploymentPhase.VERIFYING_ARCHIVE to setOf(
                DeploymentPhase.VERIFYING_ARCHIVE,
                DeploymentPhase.DOWNLOADING_ROOTFS,
                DeploymentPhase.EXTRACTING_ROOTFS,
            ),
            DeploymentPhase.EXTRACTING_ROOTFS to setOf(
                DeploymentPhase.EXTRACTING_ROOTFS,
                DeploymentPhase.INSTALLING_ROOTFS,
            ),
            DeploymentPhase.INSTALLING_ROOTFS to setOf(
                DeploymentPhase.INSTALLING_ROOTFS,
                DeploymentPhase.INITIALIZING_ENVIRONMENT,
            ),
            DeploymentPhase.INITIALIZING_ENVIRONMENT to setOf(
                DeploymentPhase.INITIALIZING_ENVIRONMENT,
                DeploymentPhase.VERIFYING_ROOTFS,
            ),
            DeploymentPhase.VERIFYING_ROOTFS to setOf(
                DeploymentPhase.VERIFYING_ROOTFS,
                DeploymentPhase.REGISTERING_ROOTFS,
            ),
            DeploymentPhase.REGISTERING_ROOTFS to setOf(DeploymentPhase.REGISTERING_ROOTFS),
            DeploymentPhase.COMPLETED to emptySet(),
            DeploymentPhase.FAILED to emptySet(),
            DeploymentPhase.CANCELLED to emptySet(),
        )
    }
}
