package com.zerostudio.idea.actions.compose.keyboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.ActionInvoker
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.shortcut.ShortcutRegistrySnapshot
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope

/**
 * Connects the Compose shortcut host to the unified Actions execution pipeline.
 *
 * The host supplies definition lookup from its authoritative ActionRegistry snapshot. The
 * ActionInvoker remains responsible for context capture, task ownership, parameter construction,
 * execution policy and Dispatcher invocation. Lookup misses and invocation exceptions are surfaced
 * to explicit host callbacks; this modifier never silently drops a resolved shortcut.
 *
 * The definition lookup callback must be safe to call from a hardware-key event and must return
 * only definitions currently registered by the host. The ActionDispatcher independently validates
 * registration immediately before execution to reject stale definitions.
 */
@Composable
fun Modifier.actionShortcutInvoker(
    registrySnapshot: ShortcutRegistrySnapshot,
    activeScope: ShortcutScope,
    definitionForAction: (ActionId) -> ActionDefinition?,
    invoker: ActionInvoker,
    onMissingDefinition: (ActionId) -> Unit,
    onDispatchFailure: (ActionId, Exception) -> Unit,
    sequenceTimeoutMillis: Long = 900L,
): Modifier = actionShortcutHandler(
    registrySnapshot = registrySnapshot,
    activeScope = activeScope,
    onAction = { actionId ->
        val definition = definitionForAction(actionId)
        if (definition == null) {
            onMissingDefinition(actionId)
        } else {
            try {
                invoker.invoke(definition, ActionSource.SHORTCUT)
            } catch (failure: Exception) {
                onDispatchFailure(actionId, failure)
            }
        }
    },
    sequenceTimeoutMillis = sequenceTimeoutMillis,
}
