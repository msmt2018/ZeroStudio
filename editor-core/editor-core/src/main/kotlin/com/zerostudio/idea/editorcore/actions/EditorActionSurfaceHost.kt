package com.zerostudio.idea.editorcore.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.zerostudio.idea.actions.compose.host.ComposeActionHost
import com.zerostudio.idea.actions.compose.host.ComposeActionHostScope
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionParameters
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition

/**
 * Lifecycle state of one Editor feature action surface.
 *
 * [Ready] carries the exact immutable context published by the session and a short-lived invocation
 * scope. The scope remains subject to ComposeActionHost's tree/registry/context freshness checks.
 */
sealed interface EditorActionSurfaceState {
  data object Loading : EditorActionSurfaceState

  data class Ready(
    val context: ActionContext,
    val host: ComposeActionHostScope,
  ) : EditorActionSurfaceState

  data class Failed(
    val message: String,
    val failureType: String,
  ) : EditorActionSurfaceState {
    init {
      require(message.isNotBlank())
      require(failureType.isNotBlank())
    }
  }

  data object Detached : EditorActionSurfaceState
}

/**
 * Connects one attached EditorSession to the unified Compose Action Host.
 *
 * The [EditorActionRuntime] and [EditorActionSessionHandle] are created and closed by the editor
 * owner, not by this composable. This surface observes the session's versioned context stream,
 * resolves the requested Core ActionTree against the runtime's immutable registry snapshot and
 * routes invocations through ActionInvoker/ActionDispatcher. It never calls a handler directly or
 * creates a task owner.
 *
 * A handle from another runtime, a detached handle, or a closed runtime is rendered as [Detached]
 * and cannot dispatch. When the session publishes a new context revision, ComposeActionHost
 * invalidates the old tree snapshot before accepting another invocation.
 */
@Composable
fun EditorActionSurfaceHost(
  runtime: EditorActionRuntime,
  session: EditorActionSessionHandle,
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
  content: @Composable (EditorActionSurfaceState) -> Unit,
) {
  val contextState by session.contextState.collectAsState()

  if (!runtime.ownsSession(session)) {
    content(EditorActionSurfaceState.Detached)
    return
  }

  when (val published = contextState) {
    EditorActionContextState.Loading -> content(EditorActionSurfaceState.Loading)
    EditorActionContextState.Detached -> content(EditorActionSurfaceState.Detached)
    is EditorActionContextState.Failed -> content(
      EditorActionSurfaceState.Failed(
        message = published.message,
        failureType = published.failureType,
      ),
    )
    is EditorActionContextState.Ready -> {
      ComposeActionHost(
        runtime = runtime.actions,
        owner = session.owner,
        context = published.context,
        tree = tree,
        parameters = parameters,
        executionPolicy = executionPolicy,
        concurrencyPolicy = concurrencyPolicy,
        timeoutMillis = timeoutMillis,
        onResolutionFailure = onResolutionFailure,
        onInvocationFailure = onInvocationFailure,
        captureDiagnostics = captureDiagnostics,
      ) { host ->
        content(
          EditorActionSurfaceState.Ready(
            context = published.context,
            host = host,
          ),
        )
      }
    }
  }
}
