package com.zerostudio.idea.actions.compose.host

import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot

/**
 * Immutable resolution state exposed by [ComposeActionHost].
 *
 * A failed state deliberately retains only diagnostic text and the exception type. The original
 * Throwable is delivered to the host callback and is not kept in Compose state, where it could
 * retain arbitrary application objects.
 */
sealed interface ComposeActionHostState {
    data object Loading : ComposeActionHostState

    data class Ready(
        val definition: ActionTreeDefinition,
        val snapshot: ActionTreeSnapshot,
        val resolutionGeneration: Long,
    ) : ComposeActionHostState {
        init {
            require(resolutionGeneration >= 0L)
        }
    }

    data class Failed(
        val message: String,
        val failureType: String,
    ) : ComposeActionHostState {
        init {
            require(message.isNotBlank())
            require(failureType.isNotBlank())
        }
    }
}

/**
 * Short-lived action surface binding supplied to the content slot of [ComposeActionHost].
 *
 * The scope does not own the ActionRuntime or ActionTaskOwner. Leaving composition cancels only
 * tree resolution work started by this composable; it does not cancel already-dispatched tasks.
 */
class ComposeActionHostScope internal constructor(
    val state: ComposeActionHostState,
    private val invokeAction: (ActionId, ActionSource) -> ActionDispatchResult,
    private val retryResolution: () -> Unit,
) {
    /**
     * Dispatches an action only when it belongs to the latest resolved tree and is interactable.
     * The dispatcher independently re-evaluates the handler before execution.
     */
    fun invoke(
        actionId: ActionId,
        source: ActionSource,
    ): ActionDispatchResult =
        invokeAction(actionId, source)

    /** Retries a failed or stale tree resolution without changing the tree or context revision. */
    fun retry() = retryResolution()
}
