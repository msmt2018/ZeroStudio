package com.zerostudio.idea.terminal.runtime.deployment

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-local deployment state authority.
 *
 * Android service ownership and durable recovery are layered above this class.
 * All transitions are synchronized and duplicate starts return the active task
 * instead of creating a second deployment.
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

    fun transition(
        taskId: String,
        phase: DeploymentPhase,
        message: String,
        progress: DeploymentProgress? = null,
    ): DeploymentSnapshot = synchronized(lock) {
        val current = requireCurrentTask(taskId)
        require(current.isActive) { "Cannot transition a terminal deployment: ${current.phase}" }
        require(phase in DeploymentSnapshot.ACTIVE_PHASES || phase in DeploymentSnapshot.TERMINAL_PHASES) {
            "IDLE is not a valid deployment transition"
        }
        require(phase != DeploymentPhase.FAILED && phase != DeploymentPhase.CANCELLED) {
            "Use fail() or cancel() to enter terminal failure states"
        }
        require(phase.ordinal >= current.phase.ordinal) {
            "Deployment phase cannot move backwards: ${current.phase} -> $phase"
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
    ): DeploymentSnapshot = finish(
        taskId = taskId,
        phase = DeploymentPhase.FAILED,
        message = errorMessage,
        errorCode = errorCode,
        errorMessage = errorMessage,
    )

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
}
