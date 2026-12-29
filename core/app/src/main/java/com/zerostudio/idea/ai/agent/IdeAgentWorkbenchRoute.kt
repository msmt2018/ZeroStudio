package com.zerostudio.idea.ai.agent

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.zerostudio.ai.agent.ui.AgentWorkbenchScreen
import com.zerostudio.ai.agent.ui.IdeAgentWorkbenchViewModel

/**
 * Connects the presentation-only Compose panel to the host-owned ViewModel.
 *
 * The caller must obtain the ViewModel from the feature's ViewModelStore and must open its
 * runtime component through IdeAgentRuntimeSessionManager before rendering this route.
 */
@Composable
fun IdeAgentWorkbenchRoute(
    viewModel: IdeAgentWorkbenchViewModel,
    onCollapseEditor: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsState()
    AgentWorkbenchScreen(
        state = state,
        onDraftChange = viewModel::setDraft,
        onModeChange = viewModel::setMode,
        onThinkingDepthChange = viewModel::setThinkingDepth,
        onSend = viewModel::send,
        onCollapseEditor = onCollapseEditor,
        onPauseRun = viewModel::pauseRun,
        onResumeRun = viewModel::resumeRun,
        onCancelRun = { viewModel.cancelRun() },
        onApprovalDecision = { approvalId, approved, invocationDigest ->
            viewModel.approve(
                approvalId = approvalId,
                approved = approved,
                invocationDigest = invocationDigest,
                reason = if (approved) "Approved in IDE Workbench" else "Denied in IDE Workbench",
            )
        },
        onReloadSnapshot = viewModel::reloadSnapshot,
        modifier = modifier,
    )
}
