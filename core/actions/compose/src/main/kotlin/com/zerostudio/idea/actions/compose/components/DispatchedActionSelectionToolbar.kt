package com.zerostudio.idea.actions.compose.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.ActionInvoker
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode

/**
 * Selection toolbar bound to the host-owned unified action dispatcher.
 *
 * The caller supplies a resolved immutable snapshot and an invoker whose Context supplier and
 * TaskOwner are scoped to the owning editor/session. Each click creates a fresh execution request
 * through [ActionInvoker]; handlers are never called by the renderer. The dispatcher performs its
 * own live-state evaluation immediately before execution.
 *
 * [onDispatchResult] receives admission outcomes (Started, Joined, Dropped, Replaced or Rejected)
 * so the host can observe and report task lifecycle without coupling the renderer to a ViewModel,
 * editor implementation or global task registry.
 */
@Composable
fun DispatchedActionSelectionToolbar(
    snapshot: ActionTreeSnapshot,
    invoker: ActionInvoker,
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
            val result = invoker.invoke(action.definition, ActionSource.TOOLBAR)
            onDispatchResult(action, result)
        },
        modifier = modifier,
        iconContent = iconContent,
    )
}
