package com.zerostudio.idea.actions.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Selection toolbar bound to the host-owned unified action dispatcher.
 *
 * The caller supplies a resolved immutable snapshot and an invocation callback owned by the
 * editor/session runtime. Each click is delegated to that runtime; handlers are never called by
 * the renderer. The host can reject stale definitions before dispatch, and the dispatcher performs
 * its own live-state evaluation immediately before execution.
 *
 * [onDispatchResult] receives admission outcomes (Started, Joined, Dropped, Replaced or Rejected)
 * so the host can observe and report task lifecycle without coupling the renderer to a ViewModel,
 * editor implementation or global task registry.
 */
@Composable
fun DispatchedActionSelectionToolbar(
    snapshot: ActionTreeSnapshot,
    invokeAction: (ResolvedActionTreeNode.Action) -> ActionDispatchResult,
    onDispatchResult: (
        action: ResolvedActionTreeNode.Action,
        result: ActionDispatchResult,
    ) -> Unit,
    modifier: Modifier = Modifier,
    iconContent: ActionIconContent? = null,
) {
    ActionSelectionToolbar(
        snapshot = snapshot,
        onAction = { action ->
            onDispatchResult(action, invokeAction(action))
        },
        modifier = modifier,
        iconContent = iconContent,
    )
}
