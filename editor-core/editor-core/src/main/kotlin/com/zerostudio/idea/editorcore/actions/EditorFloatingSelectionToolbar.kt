package com.zerostudio.idea.editorcore.actions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.host.ComposeActionHostState
import com.zerostudio.idea.actions.compose.templates.menu.FloatingSelectionToolbarTemplate
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.feature.editor.EditorActionTrees
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Geometry for the primary selection, captured by the active editor layout in root-local pixels.
 * The byte offsets and document/context identity bind geometry to one exact ActionContext.
 * [boundsInRoot] is the union of visible selection rectangles in the toolbar host's coordinate
 * space and must be refreshed when selection, layout, scrolling, insets or font metrics change.
 *
 * This model contains no EditorSession, View, Activity, document text or layout object.
 */
@Immutable
data class EditorSelectionAnchorSnapshot(
  val editorSessionId: String,
  val contextId: ActionContextId,
  val contextRevision: ActionRevision,
  val geometryRevision: Long,
  val documentId: String,
  val documentVersion: Long,
  val anchorByteOffset: Long,
  val activeByteOffset: Long,
  val boundsInRoot: Rect,
) {
  init {
    require(editorSessionId.isNotBlank())
    require(documentId.isNotBlank())
    require(geometryRevision >= 0L)
    require(documentVersion >= 0L)
    require(anchorByteOffset >= 0L)
    require(activeByteOffset >= 0L)
    require(boundsInRoot.left.isFinite() && boundsInRoot.top.isFinite())
    require(boundsInRoot.right.isFinite() && boundsInRoot.bottom.isFinite())
    require(boundsInRoot.width > 0f && boundsInRoot.height > 0f)
  }

  fun matches(context: ActionContext): Boolean {
    val document = context.document ?: return false
    val selection = context.selection ?: return false
    return context.editorSessionId == editorSessionId &&
      context.id == contextId &&
      context.revision == contextRevision &&
      document.documentId == documentId &&
      document.version == documentVersion &&
      selection.documentId == documentId &&
      selection.documentVersion == documentVersion &&
      selection.anchorByteOffset == anchorByteOffset &&
      selection.activeByteOffset == activeByteOffset &&
      !selection.isEmpty
  }

  companion object {
    fun from(
      context: ActionContext,
      boundsInRoot: Rect,
      geometryRevision: Long,
    ): EditorSelectionAnchorSnapshot? {
      val sessionId = context.editorSessionId ?: return null
      val document = context.document ?: return null
      val selection = context.selection ?: return null
      if (selection.isEmpty) return null
      if (!boundsInRoot.left.isFinite() || !boundsInRoot.top.isFinite() ||
        !boundsInRoot.right.isFinite() || !boundsInRoot.bottom.isFinite() ||
        boundsInRoot.width <= 0f || boundsInRoot.height <= 0f) {
        return null
      }
      return EditorSelectionAnchorSnapshot(
        editorSessionId = sessionId,
        contextId = context.id,
        contextRevision = context.revision,
        geometryRevision = geometryRevision,
        documentId = document.documentId,
        documentVersion = document.version,
        anchorByteOffset = selection.anchorByteOffset,
        activeByteOffset = selection.activeByteOffset,
        boundsInRoot = boundsInRoot,
      )
    }
  }
}

/**
 * Session-owned publisher for renderer-measured selection geometry.
 * Older context or geometry revisions cannot replace newer state for the same editor session.
 * Publish null bounds with the current context/revision when selection collapses or leaves the
 * viewport; reserve [clear] for editor-session detachment so the freshness fence is retained.
 */
class EditorSelectionAnchorState {
  private val lock = Any()
  private val mutableSnapshots = MutableStateFlow<EditorSelectionAnchorSnapshot?>(null)
  private var lastEditorSessionId: String? = null
  private var lastContextRevision: ActionRevision? = null
  private var lastGeometryRevision: Long = -1L

  val snapshots: StateFlow<EditorSelectionAnchorSnapshot?> = mutableSnapshots.asStateFlow()

  fun publish(context: ActionContext, boundsInRoot: Rect?, geometryRevision: Long) {
    require(geometryRevision >= 0L)
    val next = boundsInRoot?.let {
      EditorSelectionAnchorSnapshot.from(context, it, geometryRevision)
    }
    synchronized(lock) {
      val sessionId = context.editorSessionId
      if (lastEditorSessionId == sessionId && sessionId != null) {
        val lastRevision = lastContextRevision
        if (lastRevision != null &&
          (lastRevision.value > context.revision.value ||
            (lastRevision == context.revision && lastGeometryRevision > geometryRevision))) {
          return
        }
      } else {
        lastEditorSessionId = sessionId
        lastContextRevision = null
        lastGeometryRevision = -1L
      }

      lastEditorSessionId = sessionId
      lastContextRevision = context.revision
      lastGeometryRevision = geometryRevision
      mutableSnapshots.value = next
    }
  }

  fun clear() {
    synchronized(lock) {
      lastEditorSessionId = null
      lastContextRevision = null
      lastGeometryRevision = -1L
      mutableSnapshots.value = null
    }
  }
}

/**
 * Editor-owned floating selection toolbar bound to the canonical selection ActionTree.
 *
 * The renderer publishes [selectionAnchor] from its current layout and updates it on selection,
 * scroll and layout changes. The toolbar is hidden while the Action Host is loading, failed,
 * detached or when the anchor does not match the exact current ActionContext. Dispatch always
 * routes through ComposeActionHost/ActionDispatcher.
 *
 * The caller owns the EditorActionRuntime, EditorActionSessionHandle and anchor state.
 */
@Composable
fun EditorFloatingSelectionToolbar(
  runtime: EditorActionRuntime,
  session: EditorActionSessionHandle,
  selectionAnchor: EditorSelectionAnchorState,
  modifier: Modifier = Modifier,
  viewportBounds: Rect? = null,
  iconContent: ActionIconContent,
  onActionDispatchResult: (ActionDispatchResult) -> Unit = {},
  onResolutionFailure: (Throwable) -> Unit = {},
  onInvocationFailure: (com.zerostudio.idea.actions.core.model.ActionId, Throwable) -> Unit = { _, _ -> },
  content: @Composable BoxScope.() -> Unit,
) {
  val anchor by selectionAnchor.snapshots.collectAsState()

  EditorActionSurfaceHost(
    runtime = runtime,
    session = session,
    tree = EditorActionTrees.selectionToolbar,
    onResolutionFailure = onResolutionFailure,
    onInvocationFailure = onInvocationFailure,
  ) { surface ->
    val ready = surface as? EditorActionSurfaceState.Ready
    val hostState = ready?.host?.state as? ComposeActionHostState.Ready
    if (ready == null || hostState == null) {
      Box(modifier = modifier, content = content)
    } else {
      val currentAnchor = anchor?.takeIf { it.matches(ready.context) }
      FloatingSelectionToolbarTemplate(
        snapshot = hostState.snapshot,
        visible = currentAnchor != null,
        anchorBounds = currentAnchor?.boundsInRoot,
        viewportBounds = viewportBounds,
        modifier = modifier,
        iconContent = iconContent,
        onAction = { node: ResolvedActionTreeNode.Action ->
          onActionDispatchResult(
            ready.host.invoke(node.definition.id, ActionSource.TOOLBAR),
          )
        },
        content = content,
      )
    }
  }
}
