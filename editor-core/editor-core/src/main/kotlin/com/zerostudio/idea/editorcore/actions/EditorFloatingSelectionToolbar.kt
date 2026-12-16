package com.zerostudio.idea.editorcore.actions

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.zerostudio.idea.actions.compose.ActionIconContent
import com.zerostudio.idea.actions.compose.components.ActionFloatingToolbar
import com.zerostudio.idea.actions.compose.recommendation.rememberActionRecommendations
import com.zerostudio.idea.actions.compose.host.ComposeActionHostState
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.feature.editor.EditorActionTrees
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.recommendation.ActionRecommender
import com.zerostudio.idea.actions.core.recommendation.SemanticActionRecommender
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Geometry for the primary selection, captured by the active editor layout in root-local pixels.
 *
 * The byte offsets and document/context identity bind geometry to one exact ActionContext. This
 * prevents a delayed layout callback from displaying a toolbar over a newer selection.
 * [boundsInRoot] is the union of visible selection rectangles in the same coordinate space used by
 * the floating toolbar host. It must be refreshed when selection, layout, scrolling, viewport
 * insets, font metrics or editor zoom changes.
 *
 * This model deliberately contains no EditorSession, View, Activity, document text or layout
 * object. The renderer owns geometry production; the Action Runtime remains the source of command
 * capability and execution truth.
 */
@Immutable
data class EditorSelectionAnchorSnapshot(
  val editorSessionId: String,
  val contextId: ActionContextId,
  val contextRevision: ActionRevision,
  val documentId: String,
  val documentVersion: Long,
  val anchorByteOffset: Long,
  val activeByteOffset: Long,
  val boundsInRoot: Rect,
) {
  init {
    require(editorSessionId.isNotBlank())
    require(documentId.isNotBlank())
    require(documentVersion >= 0L)
    require(anchorByteOffset >= 0L)
    require(activeByteOffset >= 0L)
    require(boundsInRoot.left.isFinite() && boundsInRoot.top.isFinite())
    require(boundsInRoot.right.isFinite() && boundsInRoot.bottom.isFinite())
    require(boundsInRoot.width > 0f && boundsInRoot.height > 0f)
  }

  /** True only when the geometry belongs to the exact current primary selection snapshot. */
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
    /**
     * Creates an anchor only when the context contains a non-collapsed primary selection and
     * complete session/document identity. Returns null when no toolbar should be displayed.
     */
    fun from(context: ActionContext, boundsInRoot: Rect): EditorSelectionAnchorSnapshot? {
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
 *
 * Publishing an older context revision cannot replace a newer anchor for the same editor session.
 * The editor host calls [publish] after each layout/selection/scroll update and [clear] when the
 * editor detaches or no primary selection remains.
 */
class EditorSelectionAnchorState {
  private val lock = Any()
  private val mutableSnapshots = MutableStateFlow<EditorSelectionAnchorSnapshot?>(null)

  val snapshots: StateFlow<EditorSelectionAnchorSnapshot?> = mutableSnapshots.asStateFlow()

  fun publish(context: ActionContext, boundsInRoot: Rect?) {
    val next = boundsInRoot?.let { EditorSelectionAnchorSnapshot.from(context, it) }
    synchronized(lock) {
      val current = mutableSnapshots.value
      if (current != null &&
        current.editorSessionId == context.editorSessionId &&
        current.contextRevision.value > context.revision.value) {
        return
      }
      mutableSnapshots.value = next
    }
  }

  fun clear() {
    synchronized(lock) {
      mutableSnapshots.value = null
    }
  }
}

/**
 * Editor-owned floating selection toolbar bound to the canonical Editor Selection Toolbar tree.
 *
 * The editor renderer publishes [selectionAnchor] from its current layout and updates it on every
 * selection/scroll/layout change. The toolbar is hidden while the Action Host is loading, failed,
 * detached, or when the anchor does not match the exact current ActionContext. Action execution is
 * always routed through ComposeActionHost/ActionDispatcher; no provider or handler is called here.
 *
 * The caller owns the EditorActionRuntime, EditorActionSessionHandle and anchor state. This
 * composable does not create, close, or retain any of those lifetimes.
 */
@Composable
private val DEFAULT_EDITOR_ACTION_RECOMMENDERS = listOf(SemanticActionRecommender())

fun EditorFloatingSelectionToolbar(
  runtime: EditorActionRuntime,
  session: EditorActionSessionHandle,
  selectionAnchor: EditorSelectionAnchorState,
  modifier: Modifier = Modifier,
  viewportBounds: Rect? = null,
  iconContent: ActionIconContent? = null,
  onActionDispatchResult: (ActionDispatchResult) -> Unit = {},
  onResolutionFailure: (Throwable) -> Unit = {},
  onInvocationFailure: (com.zerostudio.idea.actions.core.model.ActionId, Throwable) -> Unit = { _, _ -> },
  recommenders: Collection<ActionRecommender> = DEFAULT_EDITOR_ACTION_RECOMMENDERS,
  maxVisibleActions: Int = 4,
  captureDiagnostics: Boolean = false,
  debugOverlay: (@Composable (EditorActionSurfaceState.Ready) -> Unit)? = null,
  content: @Composable BoxScope.() -> Unit,
) {
  val anchor by selectionAnchor.snapshots.collectAsState()

  EditorActionSurfaceHost(
    runtime = runtime,
    session = session,
    tree = EditorActionTrees.selectionToolbar,
    onResolutionFailure = onResolutionFailure,
    onInvocationFailure = onInvocationFailure,
    captureDiagnostics = captureDiagnostics || debugOverlay != null,
  ) { surface ->
    val ready = surface as? EditorActionSurfaceState.Ready
    val hostState = ready?.host?.state as? ComposeActionHostState.Ready
    if (ready == null || hostState == null) {
      Box(modifier = modifier, content = content)
    } else {
      val currentAnchor = anchor?.takeIf { it.matches(ready.context) }
      val recommendations = rememberActionRecommendations(
        context = ready.context,
        snapshot = hostState.snapshot,
        recommenders = recommenders,
      )
      var overflowExpanded by remember(ready.context.id, ready.context.revision) {
        mutableStateOf(false)
      }
      ActionFloatingToolbar(
        snapshot = hostState.snapshot,
        visible = currentAnchor != null,
        anchorBounds = currentAnchor?.boundsInRoot,
        viewportBounds = viewportBounds,
        modifier = modifier,
        iconContent = iconContent,
        recommendations = recommendations,
        maxVisibleActions = maxVisibleActions,
        overflowExpanded = overflowExpanded,
        onOverflowExpandedChange = { overflowExpanded = it },
        onAction = { node: ResolvedActionTreeNode.Action ->
          onActionDispatchResult(
            ready.host.invoke(node.definition.id, ActionSource.SELECTION_TOOLBAR),
          )
        },
        content = {
          content()
          debugOverlay?.invoke(ready)
        },
      )
    }
  }
}
