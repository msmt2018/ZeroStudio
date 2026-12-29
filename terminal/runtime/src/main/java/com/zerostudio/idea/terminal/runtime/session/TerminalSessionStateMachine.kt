package com.zerostudio.idea.terminal.runtime.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Strict, process-local authority for one terminal session lifecycle.
 */
class TerminalSessionStateMachine(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private var sessionGeneration = 0L
    private val mutableSnapshot = MutableStateFlow(TerminalSessionSnapshot())
    val snapshot: StateFlow<TerminalSessionSnapshot> = mutableSnapshot.asStateFlow()

    fun begin(sessionId: String, rootfsId: String): TerminalSessionSnapshot =
        synchronized(lock) {
            require(sessionId.isNotBlank()) { "Session id must not be blank" }
            require(rootfsId.isNotBlank()) { "Rootfs id must not be blank" }
            val current = mutableSnapshot.value
            require(current.phase == TerminalSessionPhase.IDLE || current.isTerminal) {
                "A session is already active: ${current.sessionId}"
            }
            check(sessionGeneration < Long.MAX_VALUE) { "Session generation exhausted" }
            sessionGeneration += 1L
            val now = clock()
            TerminalSessionSnapshot(
                sessionId = sessionId,
                rootfsId = rootfsId,
                revision = sessionGeneration,
                phase = TerminalSessionPhase.CREATED,
                message = "Session created",
                createdAtEpochMillis = now,
                updatedAtEpochMillis = now,
            ).also { mutableSnapshot.value = it }
        }

    fun transition(
        sessionId: String,
        phase: TerminalSessionPhase,
        message: String,
    ): TerminalSessionSnapshot = synchronized(lock) {
        val current = requireSession(sessionId)
        require(phase in ALLOWED_TRANSITIONS.getValue(current.phase)) {
            "Illegal terminal session transition: ${current.phase} -> $phase"
        }
        current.copy(
            revision = current.revision + 1L,
            phase = phase,
            message = message,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun attachProcess(
        sessionId: String,
        processId: Int,
        processGroupId: Int,
    ): TerminalSessionSnapshot = synchronized(lock) {
        require(processId > 0) { "Process id must be positive" }
        require(processGroupId > 0) { "Process group id must be positive" }
        val current = requireSession(sessionId)
        require(
            current.phase == TerminalSessionPhase.STARTING_PTY ||
                current.phase == TerminalSessionPhase.STARTING_PROCESS,
        ) {
            "A process can only be attached while starting the session process"
        }
        current.copy(
            revision = current.revision + 1L,
            phase = TerminalSessionPhase.RUNNING,
            processId = processId,
            processGroupId = processGroupId,
            message = "Terminal session is running",
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun markTerminated(
        sessionId: String,
        exitCode: Int?,
        message: String = "Terminal session terminated",
    ): TerminalSessionSnapshot = synchronized(lock) {
        val current = requireSession(sessionId)
        require(
            current.phase == TerminalSessionPhase.RUNNING ||
                current.phase == TerminalSessionPhase.STOPPING ||
                current.phase == TerminalSessionPhase.FAILED,
        ) { "Cannot record process exit from ${current.phase}" }
        current.copy(
            revision = current.revision + 1L,
            phase = if (current.phase == TerminalSessionPhase.FAILED) {
                TerminalSessionPhase.FAILED
            } else {
                TerminalSessionPhase.TERMINATED
            },
            exitCode = exitCode,
            message = message,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun fail(
        sessionId: String,
        errorCode: String,
        errorMessage: String,
    ): TerminalSessionSnapshot = synchronized(lock) {
        val current = requireSession(sessionId)
        require(current.isActive) { "Cannot fail a terminal session: ${current.phase}" }
        require(errorCode.isNotBlank()) { "Error code must not be blank" }
        current.copy(
            revision = current.revision + 1L,
            phase = TerminalSessionPhase.FAILED,
            message = errorMessage,
            errorCode = errorCode,
            errorMessage = errorMessage,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    fun markOrphaned(
        sessionId: String,
        message: String = "Session process disappeared; PTY cannot be resumed",
    ): TerminalSessionSnapshot = synchronized(lock) {
        val current = requireSession(sessionId)
        require(current.isActive) { "Only an active session can become orphaned" }
        current.copy(
            revision = current.revision + 1L,
            phase = TerminalSessionPhase.ORPHANED,
            message = message,
            errorCode = "SESSION_PROCESS_LOST",
            errorMessage = message,
            updatedAtEpochMillis = clock(),
        ).also { mutableSnapshot.value = it }
    }

    private fun requireSession(sessionId: String): TerminalSessionSnapshot {
        val current = mutableSnapshot.value
        require(current.sessionId == sessionId) {
            "Terminal session mismatch: expected ${current.sessionId}, received $sessionId"
        }
        return current
    }

    private companion object {
        val ALLOWED_TRANSITIONS = mapOf(
            TerminalSessionPhase.IDLE to emptySet(),
            TerminalSessionPhase.CREATED to setOf(TerminalSessionPhase.ACQUIRING_ROOTFS),
            TerminalSessionPhase.ACQUIRING_ROOTFS to setOf(
                TerminalSessionPhase.PREPARING_RUNTIME,
                TerminalSessionPhase.STOPPING,
            ),
            TerminalSessionPhase.PREPARING_RUNTIME to setOf(
                TerminalSessionPhase.STARTING_PTY,
                TerminalSessionPhase.STARTING_PROCESS,
                TerminalSessionPhase.STOPPING,
            ),
            TerminalSessionPhase.STARTING_PTY to setOf(
                TerminalSessionPhase.RUNNING,
                TerminalSessionPhase.STOPPING,
            ),
            TerminalSessionPhase.STARTING_PROCESS to setOf(
                TerminalSessionPhase.RUNNING,
                TerminalSessionPhase.STOPPING,
            ),
            TerminalSessionPhase.RUNNING to setOf(TerminalSessionPhase.STOPPING),
            TerminalSessionPhase.STOPPING to emptySet(),
            TerminalSessionPhase.TERMINATED to emptySet(),
            TerminalSessionPhase.FAILED to emptySet(),
            TerminalSessionPhase.ORPHANED to emptySet(),
        )
    }
}