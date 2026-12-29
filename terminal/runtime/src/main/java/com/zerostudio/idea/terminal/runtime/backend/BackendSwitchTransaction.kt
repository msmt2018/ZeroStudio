package com.zerostudio.idea.terminal.runtime.backend

import com.zerostudio.idea.terminal.runtime.api.PtySize
import com.zerostudio.idea.terminal.runtime.api.RootfsId
import com.zerostudio.idea.terminal.runtime.api.RuntimeClientId
import com.zerostudio.idea.terminal.runtime.api.RuntimeLifecyclePolicy
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionId
import com.zerostudio.idea.terminal.runtime.api.RuntimeSessionPurpose
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class BackendSwitchPhase {
    REQUESTED,
    VALIDATING_TARGET,
    CAPTURING_CONTEXT,
    STOPPING_OLD_SESSION,
    CLEANING_OLD_BACKEND,
    RELEASING_OLD_LEASE,
    ACQUIRING_NEW_LEASE,
    PREPARING_NEW_BACKEND,
    STARTING_NEW_SESSION,
    RESTORING_CONTEXT,
    COMMITTED,
    CANCELLED,
    ROLLED_BACK,
    CLEANUP_BLOCKED,
    ORPHANED,
}

data class RestorableSessionContext(
    val sessionId: RuntimeSessionId,
    val rootfsId: RootfsId,
    val clientId: RuntimeClientId,
    val purpose: RuntimeSessionPurpose = RuntimeSessionPurpose.INTERACTIVE,
    val lifecycle: RuntimeLifecyclePolicy = RuntimeLifecyclePolicy.ServiceOwned,
    val workingDirectory: String = "/",
    val environment: Map<String, String> = emptyMap(),
    val ptySize: PtySize = PtySize(24, 80),
    val startupCommand: List<String> = emptyList(),
)

data class BackendSwitchSnapshot(
    val sessionId: RuntimeSessionId,
    val rootfsId: RootfsId,
    val sourceBackendId: String?,
    val targetBackendId: String,
    val phase: BackendSwitchPhase,
    val revision: Long,
    val message: String,
    val errorCode: String? = null,
    val updatedAtEpochMillis: Long,
) {
    val isTerminal: Boolean
        get() = phase in TERMINAL_PHASES

    companion object {
        val TERMINAL_PHASES = setOf(
            BackendSwitchPhase.COMMITTED,
            BackendSwitchPhase.CANCELLED,
            BackendSwitchPhase.ROLLED_BACK,
            BackendSwitchPhase.CLEANUP_BLOCKED,
            BackendSwitchPhase.ORPHANED,
        )
    }
}

class BackendSwitchStateMachine(
    sessionId: RuntimeSessionId,
    rootfsId: RootfsId,
    sourceBackendId: String?,
    targetBackendId: String,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val mutableState = MutableStateFlow(
        BackendSwitchSnapshot(
            sessionId = sessionId,
            rootfsId = rootfsId,
            sourceBackendId = sourceBackendId,
            targetBackendId = targetBackendId,
            phase = BackendSwitchPhase.REQUESTED,
            revision = 1L,
            message = "Backend switch requested",
            updatedAtEpochMillis = clock(),
        ),
    )
    val state: StateFlow<BackendSwitchSnapshot> = mutableState.asStateFlow()

    fun transition(phase: BackendSwitchPhase, message: String, errorCode: String? = null): BackendSwitchSnapshot {
        val current = mutableState.value
        require(!current.isTerminal) { "Cannot transition a terminal switch transaction: ${current.phase}" }
        require(phase in ALLOWED_TRANSITIONS.getValue(current.phase)) {
            "Illegal backend switch transition: ${current.phase} -> $phase"
        }
        return current.copy(
            phase = phase,
            revision = current.revision + 1L,
            message = message,
            errorCode = errorCode,
            updatedAtEpochMillis = clock(),
        ).also { mutableState.value = it }
    }

    private companion object {
        val FAILURE_TARGETS = setOf(
            BackendSwitchPhase.CANCELLED,
            BackendSwitchPhase.ROLLED_BACK,
            BackendSwitchPhase.CLEANUP_BLOCKED,
            BackendSwitchPhase.ORPHANED,
        )
        val ALLOWED_TRANSITIONS = mapOf(
            BackendSwitchPhase.REQUESTED to (setOf(BackendSwitchPhase.VALIDATING_TARGET) + FAILURE_TARGETS),
            BackendSwitchPhase.VALIDATING_TARGET to (setOf(BackendSwitchPhase.CAPTURING_CONTEXT) + FAILURE_TARGETS),
            BackendSwitchPhase.CAPTURING_CONTEXT to (setOf(BackendSwitchPhase.STOPPING_OLD_SESSION) + FAILURE_TARGETS),
            BackendSwitchPhase.STOPPING_OLD_SESSION to (setOf(BackendSwitchPhase.CLEANING_OLD_BACKEND) + FAILURE_TARGETS),
            BackendSwitchPhase.CLEANING_OLD_BACKEND to (setOf(BackendSwitchPhase.RELEASING_OLD_LEASE) + FAILURE_TARGETS),
            BackendSwitchPhase.RELEASING_OLD_LEASE to (setOf(BackendSwitchPhase.ACQUIRING_NEW_LEASE) + FAILURE_TARGETS),
            BackendSwitchPhase.ACQUIRING_NEW_LEASE to (setOf(BackendSwitchPhase.PREPARING_NEW_BACKEND) + FAILURE_TARGETS),
            BackendSwitchPhase.PREPARING_NEW_BACKEND to (setOf(BackendSwitchPhase.STARTING_NEW_SESSION) + FAILURE_TARGETS),
            BackendSwitchPhase.STARTING_NEW_SESSION to (setOf(BackendSwitchPhase.RESTORING_CONTEXT) + FAILURE_TARGETS),
            BackendSwitchPhase.RESTORING_CONTEXT to (setOf(BackendSwitchPhase.COMMITTED) + FAILURE_TARGETS),
            BackendSwitchPhase.COMMITTED to emptySet(),
            BackendSwitchPhase.CANCELLED to emptySet(),
            BackendSwitchPhase.ROLLED_BACK to emptySet(),
            BackendSwitchPhase.CLEANUP_BLOCKED to emptySet(),
            BackendSwitchPhase.ORPHANED to emptySet(),
        )
    }
}