package com.zerostudio.idea.terminal.runtime.session

enum class TerminalSessionPhase {
    IDLE,
    CREATED,
    ACQUIRING_ROOTFS,
    PREPARING_RUNTIME,
    STARTING_PTY,
    STARTING_PROCESS,
    RUNNING,
    STOPPING,
    TERMINATED,
    FAILED,
    ORPHANED,
}

data class TerminalSessionSnapshot(
    val sessionId: String? = null,
    val rootfsId: String? = null,
    val revision: Long = 0L,
    val phase: TerminalSessionPhase = TerminalSessionPhase.IDLE,
    val processId: Int? = null,
    val processGroupId: Int? = null,
    val exitCode: Int? = null,
    val message: String = "",
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val createdAtEpochMillis: Long? = null,
    val updatedAtEpochMillis: Long = System.currentTimeMillis(),
) {
    val isActive: Boolean
        get() = phase in ACTIVE_PHASES

    val isTerminal: Boolean
        get() = phase in TERMINAL_PHASES

    companion object {
        val ACTIVE_PHASES = setOf(
            TerminalSessionPhase.CREATED,
            TerminalSessionPhase.ACQUIRING_ROOTFS,
            TerminalSessionPhase.PREPARING_RUNTIME,
            TerminalSessionPhase.STARTING_PTY,
            TerminalSessionPhase.STARTING_PROCESS,
            TerminalSessionPhase.RUNNING,
            TerminalSessionPhase.STOPPING,
        )

        val TERMINAL_PHASES = setOf(
            TerminalSessionPhase.TERMINATED,
            TerminalSessionPhase.FAILED,
            TerminalSessionPhase.ORPHANED,
        )
    }
}

enum class TerminalCommandPhase {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED,
    CANCELLED,
    TIMED_OUT,
}

data class TerminalCommandSnapshot(
    val commandId: String,
    val sessionId: String,
    val sequence: Long,
    val command: String,
    val phase: TerminalCommandPhase = TerminalCommandPhase.QUEUED,
    val startedAtEpochMillis: Long? = null,
    val completedAtEpochMillis: Long? = null,
    val exitCode: Int? = null,
    val errorMessage: String? = null,
) {
    val isTerminal: Boolean
        get() = phase in TERMINAL_PHASES

    companion object {
        val TERMINAL_PHASES = setOf(
            TerminalCommandPhase.SUCCEEDED,
            TerminalCommandPhase.FAILED,
            TerminalCommandPhase.CANCELLED,
            TerminalCommandPhase.TIMED_OUT,
        )
    }
}
