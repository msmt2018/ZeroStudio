package com.zerostudio.idea.actions.compose.host

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import com.zerostudio.idea.actions.compose.ActionInvoker
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionParameters
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import java.util.ArrayDeque
import kotlinx.coroutines.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Binds one resolved ActionTree to an explicit host-owned runtime and task owner.
 *
 * This composable is intentionally lifecycle-neutral: it neither creates nor closes the runtime or
 * owner. The caller must create those objects at the correct Application/Project/Editor/Screen
 * lifetime and close them there. Disposing this composable cancels its in-flight resolution only;
 * already-dispatched work follows the supplied ActionTaskOwner policy.
 *
 * Resolution is invalidated by tree identity/revision, context identity/revision, registry version,
 * or an explicit [ComposeActionHostScope.retry]. Invocation is rejected when the displayed tree
 * no longer matches the current context or registry snapshot. ActionDispatcher performs a second,
 * authoritative evaluate before executing the handler.
 */
@Composable
fun ComposeActionHost(
    runtime: ActionRuntime,
    owner: ActionTaskOwner,
    context: ActionContext,
    tree: ActionTreeDefinition,
    parameters: (ActionDefinition) -> ActionParameters = { ActionParameters.Empty },
    executionPolicy: (ActionDefinition) -> ActionExecutionPolicy = {
        ActionExecutionPolicy.Cpu
    },
    concurrencyPolicy: (ActionDefinition) -> ActionConcurrencyPolicy = {
        ActionConcurrencyPolicy.PARALLEL
    },
    timeoutMillis: (ActionDefinition) -> Long? = { null },
    onResolutionFailure: (Throwable) -> Unit = {},
    onInvocationFailure: (ActionId, Throwable) -> Unit = { _, _ -> },
    captureDiagnostics: Boolean = false,
    content: @Composable (ComposeActionHostScope) -> Unit,
) {
    val registrySnapshot by runtime.actionSnapshots.collectAsState()
    var retryGeneration by remember(runtime) { mutableLongStateOf(0L) }
    val hostActive = remember(runtime, owner) { AtomicBoolean(true) }
    DisposableEffect(hostActive) {
        onDispose { hostActive.set(false) }
    }

    val currentContext = rememberUpdatedState(context)
    val currentTree = rememberUpdatedState(tree)
    val currentRegistrySnapshot = rememberUpdatedState(registrySnapshot)
    val currentParameters = rememberUpdatedState(parameters)
    val currentExecutionPolicy = rememberUpdatedState(executionPolicy)
    val currentConcurrencyPolicy = rememberUpdatedState(concurrencyPolicy)
    val currentTimeoutMillis = rememberUpdatedState(timeoutMillis)
    val resolutionFailureHandler = rememberUpdatedState(onResolutionFailure)
    val invocationFailureHandler = rememberUpdatedState(onInvocationFailure)

    val invoker = remember(runtime, owner) {
        ActionInvoker(
            dispatcher = runtime.dispatcher,
            owner = owner,
            context = { currentContext.value },
            parameters = { definition -> currentParameters.value(definition) },
            executionPolicy = { definition -> currentExecutionPolicy.value(definition) },
            concurrencyPolicy = { definition -> currentConcurrencyPolicy.value(definition) },
            timeoutMillis = { definition -> currentTimeoutMillis.value(definition) },
        )
    }

    val state by produceState<ComposeActionHostState>(
        ComposeActionHostState.Loading,
        runtime,
        tree,
        context.id,
        context.revision,
        registrySnapshot.version,
        retryGeneration,
        captureDiagnostics,
    ) {
        value = ComposeActionHostState.Loading
        try {
            value = ComposeActionHostState.Ready(
                definition = tree,
                snapshot = runtime.resolveTree(tree, context, captureDiagnostics),
                resolutionGeneration = retryGeneration,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            value = ComposeActionHostState.Failed(
                message = failure.message?.takeIf(String::isNotBlank)
                    ?: failure::class.java.simpleName.ifBlank { "Action tree resolution failed" },
                failureType = failure::class.java.name,
            )
            resolutionFailureHandler.value(failure)
        }
    }

    val currentState = rememberUpdatedState(state)
    val invokeAction: (ActionId, ActionSource) -> ActionDispatchResult = remember(runtime, owner) {
        { actionId, source ->
            val ready = currentState.value as? ComposeActionHostState.Ready
            val activeContext = currentContext.value
            val activeRegistry = currentRegistrySnapshot.value

            when {
                !hostActive.get() -> ActionDispatchResult.Rejected(
                    "The action host is no longer active",
                )
                ready == null -> ActionDispatchResult.Rejected(
                    "The action tree is not ready",
                )
                ready.resolutionGeneration != retryGeneration ->
                    ActionDispatchResult.Rejected(
                        "The action tree has been invalidated and is being resolved again",
                    )
                ready.definition != currentTree.value ||
                    ready.snapshot.treeId != currentTree.value.id ||
                    ready.snapshot.treeRevision != currentTree.value.revision ->
                    ActionDispatchResult.Rejected(
                        "The action tree belongs to an outdated tree definition",
                    )
                ready.snapshot.contextId != activeContext.id ||
                    ready.snapshot.contextRevision != activeContext.revision ->
                    ActionDispatchResult.Rejected(
                        "The action tree belongs to an outdated context revision",
                    )
                ready.snapshot.registryVersion != activeRegistry.version ->
                    ActionDispatchResult.Rejected(
                        "The action tree belongs to an outdated action registry version",
                    )
                else -> {
                    val action = ready.snapshot.findAction(actionId)
                    when {
                        action == null -> ActionDispatchResult.Rejected(
                            "Action '$actionId' is not part of the current action tree",
                        )
                        !action.state.isInteractable -> ActionDispatchResult.Rejected(
                            action.state.disabledReason
                                ?: "Action '$actionId' is not currently available",
                        )
                        else -> try {
                            invoker.invoke(action.definition, source)
                        } catch (failure: Exception) {
                            invocationFailureHandler.value(actionId, failure)
                            ActionDispatchResult.Rejected(
                                failure.message?.takeIf(String::isNotBlank)
                                    ?: failure::class.java.simpleName.ifBlank {
                                        "Action dispatch failed"
                                    },
                            )
                        }
                    }
                }
            }
        }
    }

    val retry = remember(runtime, owner) {
        {
            if (hostActive.get()) {
                retryGeneration = Math.incrementExact(retryGeneration)
            }
        }
    }

    val scope = remember(state, invokeAction, retry) {
        ComposeActionHostScope(
            state = state,
            invokeAction = invokeAction,
            retryResolution = retry,
        )
    }
    content(scope)
}

private fun ActionTreeSnapshot.findAction(
    actionId: ActionId,
): ResolvedActionTreeNode.Action? {
    val pending = ArrayDeque<ResolvedActionTreeNode>()
    nodes.asReversed().forEach(pending::addLast)

    while (pending.isNotEmpty()) {
        when (val node = pending.removeLast()) {
            is ResolvedActionTreeNode.Action -> {
                if (node.definition.id == actionId) return node
            }
            is ResolvedActionTreeNode.Group -> node.children.asReversed().forEach(pending::addLast)
            is ResolvedActionTreeNode.Submenu -> node.children.asReversed().forEach(pending::addLast)
            is ResolvedActionTreeNode.Separator,
            is ResolvedActionTreeNode.Header -> Unit
        }
    }
    return null
}
