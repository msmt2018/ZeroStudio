package com.zerostudio.idea.terminal.runtime.deployment

import java.util.UUID

enum class DeploymentPhase {
    IDLE,
    PREPARING,
    DOWNLOADING_ROOTFS,
    DOWNLOADING_CHECKSUM,
    VERIFYING_ARCHIVE,
    EXTRACTING_ROOTFS,
    INSTALLING_ROOTFS,
    INITIALIZING_ENVIRONMENT,
    VERIFYING_ROOTFS,
    REGISTERING_ROOTFS,
    COMPLETED,
    FAILED,
    CANCELLED,
}

enum class DeploymentLogLevel {
    DEBUG,
    INFO,
    WARNING,
    ERROR,
}

data class DeploymentProgress(
    val completedBytes: Long? = null,
    val totalBytes: Long? = null,
    val completedSteps: Int? = null,
    val totalSteps: Int? = null,
) {
    init {
        require(completedBytes == null || completedBytes >= 0L)
        require(totalBytes == null || totalBytes >= 0L)
        require(completedSteps == null || completedSteps >= 0)
        require(totalSteps == null || totalSteps >= 0)
        require(completedBytes == null || totalBytes == null || completedBytes <= totalBytes)
        require(completedSteps == null || totalSteps == null || completedSteps <= totalSteps)
    }

    val percentage: Int?
        get() = when {
            totalBytes != null && totalBytes > 0L && completedBytes != null ->
                ((completedBytes.toDouble() / totalBytes.toDouble()) * 100.0).toInt().coerceIn(0, 100)
            totalSteps != null && totalSteps > 0 && completedSteps != null ->
                ((completedSteps.toLong() * 100L) / totalSteps.toLong()).toInt().coerceIn(0, 100)
            else -> null
        }
}

data class DeploymentSnapshot(
    val taskId: String? = null,
    val revision: Long = 0L,
    val phase: DeploymentPhase = DeploymentPhase.IDLE,
    val progress: DeploymentProgress? = null,
    val message: String = "",
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val startedAtEpochMillis: Long? = null,
    val updatedAtEpochMillis: Long = System.currentTimeMillis(),
    val logs: List<String> = emptyList(),
) {
    val isActive: Boolean
        get() = phase in ACTIVE_PHASES

    val isTerminal: Boolean
        get() = phase in TERMINAL_PHASES

    companion object {
        val ACTIVE_PHASES = setOf(
            DeploymentPhase.PREPARING,
            DeploymentPhase.DOWNLOADING_ROOTFS,
            DeploymentPhase.DOWNLOADING_CHECKSUM,
            DeploymentPhase.VERIFYING_ARCHIVE,
            DeploymentPhase.EXTRACTING_ROOTFS,
            DeploymentPhase.INSTALLING_ROOTFS,
            DeploymentPhase.VERIFYING_ROOTFS,
            DeploymentPhase.INITIALIZING_ENVIRONMENT,
            DeploymentPhase.REGISTERING_ROOTFS,
        )

        val TERMINAL_PHASES = setOf(
            DeploymentPhase.COMPLETED,
            DeploymentPhase.FAILED,
            DeploymentPhase.CANCELLED,
        )
    }
}

data class DeploymentLogEvent(
    val taskId: String,
    val sequence: Long,
    val timestampEpochMillis: Long,
    val phase: DeploymentPhase,
    val level: DeploymentLogLevel,
    val message: String,
)

sealed interface DeploymentStartResult {
    data class Started(val snapshot: DeploymentSnapshot) : DeploymentStartResult
    data class AlreadyRunning(val snapshot: DeploymentSnapshot) : DeploymentStartResult
}

fun newDeploymentTaskId(): String = UUID.randomUUID().toString()
