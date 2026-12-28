package com.zerostudio.idea.actions.compose.menubar.host

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.host.ComposeActionHost
import com.zerostudio.idea.actions.compose.host.ComposeActionHostScope
import com.zerostudio.idea.actions.compose.host.ComposeActionHostState
import com.zerostudio.idea.actions.compose.menubar.components.ActionMenuBar
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistry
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
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot

/**
 * Registry-backed desktop menu bar wired to the existing ComposeActionHost and ActionRuntime.
 *
 * One host is created per registered menu tree. It resolves the menu snapshot and provides the
 * dispatch scope; this component owns neither ActionRuntime nor ActionTaskOwner and never invokes
 * handlers directly. All menu commands are dispatched with ActionSource.MENU.
 */
@Composable
fun ActionMenuBarHost(
    registry: ActionMenuBarRegistry,
    runtime: ActionRuntime,
    owner: ActionTaskOwner,
    context: ActionContext,
    modifier: Modifier = Modifier,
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
) {
    val menus = registry.menus.value
    val snapshots = remember { mutableStateMapOf<ActionMenuBarMenuId, ActionTreeSnapshot>() }
    val dispatchers = remember {
        mutableStateMapOf<ActionMenuBarMenuId, (ActionId) -> ActionDispatchResult>()
    }

    val menuSnapshots = menus.mapNotNull { menu ->
        snapshots[menu.id]?.let { menu to it }
    }.toMap()

    Column(modifier = modifier) {
        ActionMenuBar(
            menus = menus,
            snapshots = menuSnapshots,
            onAction = { menu, action ->
                dispatchers[menu.id]?.invoke(action.definition.id)
            },
        )

        menus.forEach { menu ->
            key(menu.id) {
                DisposableEffect(menu.id) {
                    onDispose {
                        snapshots.remove(menu.id)
                        dispatchers.remove(menu.id)
                    }
                }

                ComposeActionHost(
                    runtime = runtime,
                    owner = owner,
                    context = context,
                    tree = menu.tree,
                    parameters = parameters,
                    executionPolicy = executionPolicy,
                    concurrencyPolicy = concurrencyPolicy,
                    timeoutMillis = timeoutMillis,
                    onResolutionFailure = onResolutionFailure,
                    onInvocationFailure = onInvocationFailure,
                ) { scope ->
                    SideEffect {
                        val ready = scope.state as? ComposeActionHostState.Ready
                        if (ready == null) {
                            snapshots.remove(menu.id)
                            dispatchers.remove(menu.id)
                        } else {
                            snapshots[menu.id] = ready.snapshot
                            dispatchers[menu.id] = { actionId ->
                                scope.invoke(actionId, ActionSource.MENU)
                            }
                        }
                    }
                }
            }
        }
    }
}
