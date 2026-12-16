package com.zerostudio.idea.editorcore.actions

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.host.ComposeActionHostState
import com.zerostudio.idea.actions.compose.inspector.ActionInspectorOverlay

/**
 * Editor-scoped debug inspector adapter. It accepts the same ready surface state used by the
 * editor UI, so the inspector observes the exact Context and resolved snapshot being rendered.
 * This adapter is compiled only in the editor-core debug variant.
 */
@Composable
fun EditorActionInspectorOverlay(
  runtime: EditorActionRuntime,
  surface: EditorActionSurfaceState,
  modifier: Modifier = Modifier,
  initiallyExpanded: Boolean = false,
) {
  val ready = surface as? EditorActionSurfaceState.Ready ?: return
  val host = ready.host.state as? ComposeActionHostState.Ready ?: return

  ActionInspectorOverlay(
    context = ready.context,
    treeSnapshot = host.snapshot,
    dispatcher = runtime.actions.dispatcher,
    taskSnapshots = runtime.actions.taskSnapshots,
    maxActiveTasks = runtime.actions.maxActiveTasks,
    modifier = modifier,
    initiallyExpanded = initiallyExpanded,
  )
}
