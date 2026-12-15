package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionSnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.EditorMode
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.session.EditorSession
import kotlinx.coroutines.CancellationException

/**
 * Resolves selection state and mutations through the current EditorSession on every call.
 * Context identity, document identity/version and primary cursor endpoints are all revalidated;
 * an old palette/menu snapshot cannot mutate a newer selection.
 */
internal class EditorSessionSelectionGateway(
  private val resolveSession: (String) -> EditorSession?,
) : EditorSelectionGateway {

  override suspend fun inspect(context: ActionContext): EditorSelectionSnapshot {
    val current = openCurrent(context) ?: return EditorSelectionSnapshot.Unavailable
    try {
      val state = current.session.stateFlow.value
      val primary = state.cursor.primary
      val selected = !primary.isCollapsed
      val start = minOf(primary.anchor.byteOffset, primary.active.byteOffset)
      val end = maxOf(primary.anchor.byteOffset, primary.active.byteOffset)
      return EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = current.snapshot.byteLength > 0L,
        hasSelection = selected,
        entireDocumentSelected = selected && start == 0L && end == current.snapshot.byteLength,
        canChangeSelection = !isReadOnly(current),
      )
    } finally {
      current.snapshot.close()
    }
  }

  override suspend fun execute(
    operation: EditorSelectionOperation,
    context: ActionContext,
  ): ActionResult {
    val current = openCurrent(context) ?: return failure(
      code = "editor.selection.context_stale",
      message = "The editor session or selection context is no longer current",
      retryable = true,
    )
    try {
      val state = current.session.stateFlow.value
      val primary = state.cursor.primary
      when (operation) {
        EditorSelectionOperation.SELECT_ALL -> {
          if (current.snapshot.byteLength == 0L) {
            return failure("editor.selection.document_empty", "The document is empty")
          }
          if (isReadOnly(current)) {
            return failure("editor.selection.read_only", "The editor cannot change the selection")
          }
          if (primary.anchor.byteOffset == 0L &&
            primary.active.byteOffset == current.snapshot.byteLength
          ) {
            return ActionResult.Success()
          }
          current.session.updateCursors(
            state.cursor.select(
              id = primary.id,
              anchor = TextOffset(0L),
              active = TextOffset(current.snapshot.byteLength),
            ),
          )
        }
        EditorSelectionOperation.CLEAR_SELECTION -> {
          if (isReadOnly(current)) {
            return failure("editor.selection.read_only", "The editor cannot change the selection")
          }
          if (state.cursor.cursors.none { !it.isCollapsed }) return ActionResult.Success()
          val collapsed = EditorCursorSet(
            cursors = state.cursor.cursors.map { it.collapseToCaret() },
            primaryCursorId = state.cursor.primaryCursorId,
          )
          current.session.updateCursors(collapsed)
        }
      }
      return ActionResult.Success()
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      return ActionResult.Failure(
        ActionFailure(
          code = "editor.selection.operation_failed",
          message = failure.message?.takeIf(String::isNotBlank)
            ?: "The editor selection operation failed",
          retryable = true,
          cause = failure,
        ),
      )
    } finally {
      current.snapshot.close()
    }
  }

  private fun openCurrent(context: ActionContext): CurrentEditor? {
    val sessionId = context.editorSessionId ?: return null
    val document = context.document ?: return null
    val selection = context.selection ?: return null
    val session = resolveSession(sessionId) ?: return null
    val snapshot = try {
      session.document.snapshot()
    } catch (_: IllegalStateException) {
      return null
    }
    val state = session.stateFlow.value
    val primary = state.cursor.primary
    val valid = snapshot.documentId.value == document.documentId &&
      snapshot.version.value == document.version &&
      state.documentVersion == snapshot.version &&
      primary.anchor.byteOffset == selection.anchorByteOffset &&
      primary.active.byteOffset == selection.activeByteOffset
    if (!valid) {
      snapshot.close()
      return null
    }
    return CurrentEditor(session, snapshot)
  }

  private fun isReadOnly(current: CurrentEditor): Boolean {
    val configuration = current.session.stateFlow.value.configuration
    return current.snapshot.metadata.isReadOnly ||
      configuration.readOnly ||
      configuration.mode == EditorMode.READ_ONLY
  }

  private data class CurrentEditor(
    val session: EditorSession,
    val snapshot: DocumentSnapshot,
  )

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
  ) = ActionResult.Failure(ActionFailure(code, message, retryable))
}
