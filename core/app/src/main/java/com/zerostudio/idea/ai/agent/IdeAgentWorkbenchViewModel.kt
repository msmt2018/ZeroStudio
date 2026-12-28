package com.zerostudio.idea.ai.agent

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentRunStatus
import com.zerostudio.ai.agent.application.AgentRuntimeComponent
import com.zerostudio.ai.agent.ui.AgentWorkbenchEventReducer
import com.zerostudio.ai.agent.ui.AgentWorkbenchMessage
import com.zerostudio.ai.agent.ui.AgentWorkbenchUiState
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.update

/**
 * Creates a fully configured run request from the current presentation state.
 *
 * The host supplies provider/model/workspace/permission-profile choices. The ViewModel never
 * reads credentials or invents a workspace identity.
 */
fun interface IdeAgentRunRequestFactory {
    fun create(goal: String, state: AgentWorkbenchUiState): AgentRunRequest
}

/**
 * State owner for one Agent Workbench interaction.
 *
 * The runtime component is borrowed from IdeAgentRuntimeSessionManager. This ViewModel never
 * closes it: the feature/session host must call closeSession(sessionId) when the owning
 * interaction ends. Clearing this ViewModel cancels UI observation but does not destroy a
 * runtime that may be shared with an explicit host session.
 */
class IdeAgentWorkbenchViewModel(
    private val runtimeComponent: AgentRuntimeComponent,
    private val requestFactory: IdeAgentRunRequestFactory,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AgentWorkbenchUiState())
    val uiState: StateFlow<AgentWorkbenchUiState> = _uiState.asStateFlow()

    private var observationJob: Job? = null

    fun setDraft(value: String) {
        _uiState.update { it.copy(draft = value) }
    }

    fun setMode(mode: com.zerostudio.ai.agent.ui.AgentWorkbenchMode) {
        _uiState.update { it.copy(mode = mode) }
    }

    fun setThinkingDepth(depth: com.zerostudio.ai.agent.ui.AgentThinkingDepth) {
        _uiState.update { it.copy(thinkingDepth = depth) }
    }

    fun updateHostContext(
        activeFileLabel: String?,
        cursorLine: Int?,
        worktreeLabel: String?,
        modelSubtitle: String,
    ) {
        _uiState.update {
            it.copy(
                activeFileLabel = activeFileLabel,
                cursorLine = cursorLine,
                worktreeLabel = worktreeLabel,
                modelSubtitle = modelSubtitle,
            )
        }
    }

    fun send() {
        val current = _uiState.value
        if (!current.canSend || observationJob?.isActive == true) return

        val goal = current.draft.trim()
        val request = try {
            requestFactory.create(goal, current)
        } catch (failure: Throwable) {
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isSending = false,
                    errorMessage = failure.message ?: "Could not prepare Agent request",
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                messages = it.messages + AgentWorkbenchMessage.User(
                    id = "user-${UUID.randomUUID()}",
                    text = goal,
                ),
                draft = "",
                activeRunId = null,
                lastEventSequence = 0,
                runStatus = null,
                plan = emptyList(),
                pendingApprovals = emptyList(),
                toolActivities = emptyList(),
                hasSequenceGap = false,
                isLoading = true,
                isSending = true,
                errorMessage = null,
            )
        }

        observationJob = viewModelScope.launch {
            try {
                val snapshot = runtimeComponent.runtime.start(request)
                _uiState.update { currentState ->
                    val runState = AgentWorkbenchEventReducer.fromSnapshot(snapshot)
                    runState.copy(
                        activeFileLabel = currentState.activeFileLabel,
                        cursorLine = currentState.cursorLine,
                        worktreeLabel = currentState.worktreeLabel,
                        modelSubtitle = currentState.modelSubtitle,
                        messages = currentState.messages,
                        draft = currentState.draft,
                        mode = currentState.mode,
                        thinkingDepth = currentState.thinkingDepth,
                    )
                }

                runtimeComponent.runtime.observe(snapshot.runId)
                    .onEach { envelope ->
                        _uiState.update { currentState ->
                            AgentWorkbenchEventReducer.reduce(currentState, envelope)
                        }
                    }
                    .takeWhile {
                        _uiState.value.runStatus?.isTerminal != true &&
                            !_uiState.value.hasSequenceGap
                    }
                    .collect()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isSending = false,
                        errorMessage = failure.message ?: "Agent run failed unexpectedly",
                    )
                }
            }
        }
    }

    fun approve(approvalId: String, approved: Boolean, reason: String? = null) {
        viewModelScope.launch {
            runCatching {
                runtimeComponent.runtime.submitApproval(
                    approvalId = approvalId,
                    approved = approved,
                    reason = reason,
                )
            }.onFailure { failure ->
                if (failure is CancellationException) throw failure
                _uiState.update {
                    it.copy(errorMessage = failure.message ?: "Could not submit approval decision")
                }
            }
        }
    }

    fun cancelRun(reason: String? = "Cancelled by user") {
        val runId = _uiState.value.activeRunId ?: return
        viewModelScope.launch {
            runCatching {
                runtimeComponent.runtime.cancel(runId, reason)
            }.onFailure { failure ->
                if (failure is CancellationException) throw failure
                _uiState.update {
                    it.copy(errorMessage = failure.message ?: "Could not cancel Agent run")
                }
            }
        }
    }

    fun pauseRun() {
        val runId = _uiState.value.activeRunId ?: return
        viewModelScope.launch { runtimeComponent.runtime.pause(runId) }
    }

    fun resumeRun() {
        val runId = _uiState.value.activeRunId ?: return
        viewModelScope.launch { runtimeComponent.runtime.resume(runId) }
    }

    /**
     * Reloads the durable snapshot after a sequence gap. The caller may then reconnect/recreate
     * its observation if needed; already observed duplicate events are ignored by sequence.
     */
    fun reloadSnapshot() {
        val runId = _uiState.value.activeRunId ?: return
        viewModelScope.launch {
            val snapshot = runtimeComponent.runtime.snapshot(runId)
            if (snapshot == null) {
                _uiState.update {
                    it.copy(errorMessage = "Agent run snapshot is no longer available")
                }
                return@launch
            }
            _uiState.update { current ->
                AgentWorkbenchEventReducer.fromSnapshot(snapshot).copy(
                    activeFileLabel = current.activeFileLabel,
                    cursorLine = current.cursorLine,
                    worktreeLabel = current.worktreeLabel,
                    modelSubtitle = current.modelSubtitle,
                    messages = current.messages,
                    draft = current.draft,
                    mode = current.mode,
                    thinkingDepth = current.thinkingDepth,
                )
            }
        }
    }

    fun observeRun(runId: AgentRunId) {
        observationJob?.cancel()
        observationJob = viewModelScope.launch {
            try {
                val snapshot = runtimeComponent.runtime.snapshot(runId) ?: return@launch
                _uiState.update { current ->
                    AgentWorkbenchEventReducer.fromSnapshot(snapshot).copy(
                        activeFileLabel = current.activeFileLabel,
                        cursorLine = current.cursorLine,
                        worktreeLabel = current.worktreeLabel,
                        modelSubtitle = current.modelSubtitle,
                        messages = current.messages,
                        draft = current.draft,
                        mode = current.mode,
                        thinkingDepth = current.thinkingDepth,
                    )
                }
                runtimeComponent.runtime.observe(runId)
                    .onEach { envelope ->
                        _uiState.update { current ->
                            AgentWorkbenchEventReducer.reduce(current, envelope)
                        }
                    }
                    .takeWhile {
                        _uiState.value.runStatus?.isTerminal != true &&
                            !_uiState.value.hasSequenceGap
                    }
                    .collect()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = failure.message ?: "Could not observe Agent run")
                }
            }
        }
    }

    override fun onCleared() {
        observationJob?.cancel()
        observationJob = null
        super.onCleared()
    }
}
