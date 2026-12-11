package com.zerostudio.idea.actions.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import kotlinx.coroutines.flow.StateFlow

/**
 * Selection toolbar bound to the host-owned unified action dispatcher.
 *
 * The caller supplies the editor runtime's StateFlow of immutable snapshots and its invocation
 * callback. The component collects selection/clipboard refreshes directly from that flow. Each
 * click is delegated to the runtime; handlers are never called by the renderer. The host can reject
 * stale definitions before dispatch, and the dispatcher re-evaluates live state before execution.
 *
 * [onDispatchResult] receives admission outcomes (Started, Joined, Dropped, Replaced or Rejected)
 * so the host can observe and report task lifecycle without coupling the renderer to a ViewModel,
 * editor implementation or global task registry.
 */
@Composable
fun DispatchedActionSelectionToolbar(
    snapshots: StateFlow<ActionTreeSnapshot?>,
    invokeAction: (ResolvedActionTreeNode.Action) -> ActionDispatchResult,
    onDispatchResult: (
        action: ResolvedActionTreeNode.Action,
        result: ActionDispatchResult,
    ) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
) {
    val snapshot by snapshots.collectAsState()
    if (snapshot != null) {
        ActionSelectionToolbar(
            snapshot = requireNotNull(snapshot),
            onAction = { action ->
                onDispatchResult(action, invokeAction(action))
            },
            modifier = modifier,
            iconContent = iconContent,
        )
    }
}
