package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionValue
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionSnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.session.EditorSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Resolves editor-selection operations against the authoritative EditorSession.
 *
 * The resolver must return only the currently active session for the supplied stable session ID.
 * It must stop resolving a session before that session is closed or replaced. No Activity, View,
 * renderer, or editor widget is retained by this gateway.
 */
class EditorSessionSelectionGateway(
  private val resolveSession: (sessionId: String) -> EditorSession?,
  private val isCurrentContext: (ActionContext) -> Boolean = { true },
) : EditorSelectionGateway {

  override suspend fun inspect(context: ActionContext): EditorSelectionSnapshot {
    currentCoroutineContext().ensureActive()
    val current = resolveCurrent(context) ?: return EditorSelectionSnapshot.Unavailable
    return try {
      val cursorSet = current.sessionState.cursor
      val cursor = cursorSet.primary
      val hasSelection = cursorSet.cursors.any { !it.isCollapsed }
      EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = current.snapshot.byteLength > 0L,
        hasSelection = hasSelection,
        entireDocumentSelected = cursorSet.size == 1 &&
          !cursor.isCollapsed &&
          cursor.range.start.byteOffset == 0L &&
          cursor.range.end.byteOffset == current.snapshot.byteLength,
        // Selection and cursor movement remain available in read-only documents.
        canChangeSelection = true,
      )
    } finally {
      current.snapshot.close()
    }
  }

  override suspend fun execute(
    operation: EditorSelectionOperation,
    context: ActionContext,
  ): ActionResult {
    currentCoroutineContext().ensureActive()
    val current = resolveCurrent(context)
      ?: return failure(
        code = STALE_CONTEXT,
        message = "The editor session or selection snapshot is no longer current",
        retryable = true,
      )

    return try {
      val state = current.sessionState
      val nextCursors = when (operation) {
        EditorSelectionOperation.SELECT_ALL -> {
          if (current.snapshot.byteLength == 0L) {
            return failure(
              code = EMPTY_DOCUMENT,
              message = "An empty document cannot be selected",
            )
          }
          state.cursor
            .retainPrimary()
            .select(
              id = state.cursor.primaryCursorId,
              anchor = TextOffset(0L),
              active = TextOffset(current.snapshot.byteLength),
            )
        }

        EditorSelectionOperation.CLEAR_SELECTION -> {
          if (state.cursor.cursors.all { it.isCollapsed }) {
            return ActionResult.Success()
          }
          EditorCursorSet(
            cursors = state.cursor.cursors.map { it.collapseToCaret() },
            primaryCursorId = state.cursor.primaryCursorId,
          )
        }
      }

      currentCoroutineContext().ensureActive()
      current.session.updateCursors(nextCursors)
      ActionResult.Success()
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (cause: Exception) {
      failure(
        code = EXECUTION_FAILED,
        message = cause.message?.takeIf(String::isNotBlank)
          ?: "The editor selection could not be updated",
        retryable = true,
        cause = cause,
      )
    } finally {
      current.snapshot.close()
    }
  }

  private fun resolveCurrent(context: ActionContext): CurrentSession? {
    val sessionId = context.editorSessionId ?: return null
    if (!isCurrentContext(context)) return null
    val expectedDocument = context.document ?: return null
    val expectedSelection = context.selection ?: return null
    val session = resolveSession(sessionId) ?: return null
    val snapshot = session.document.snapshot()

    return try {
      val state = session.stateFlow.value
      val expectedFingerprint = (context.attribute(
        EditorActionContextFactory.STATE_FINGERPRINT_ATTRIBUTE,
      ) as? ActionValue.Text)?.value ?: run {
        snapshot.close()
        return null
      }
      if (expectedFingerprint != EditorActionContextFactory.stateFingerprint(state)) {
        snapshot.close()
        return null
      }
      val primary = state.cursor.primary
      val isReadOnly = snapshot.metadata.isReadOnly || state.configuration.readOnly
      val isCurrent =
        snapshot.documentId.value == expectedDocument.documentId &&
          snapshot.version.value == expectedDocument.version &&
          state.documentVersion == snapshot.version &&
          snapshot.byteLength == expectedDocument.byteLength &&
          snapshot.lineCount == expectedDocument.lineCount &&
          isReadOnly == expectedDocument.isReadOnly &&
          expectedSelection.documentId == snapshot.documentId.value &&
          expectedSelection.documentVersion == snapshot.version.value &&
          expectedSelection.anchorByteOffset == primary.anchor.byteOffset &&
          expectedSelection.activeByteOffset == primary.active.byteOffset

      if (isCurrent) {
        CurrentSession(session, snapshot, state)
      } else {
        snapshot.close()
        null
      }
    } catch (failure: Throwable) {
      snapshot.close()
      throw failure
    }
  }

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
    cause: Throwable? = null,
  ) = ActionResult.Failure(
    ActionFailure(
      code = code,
      message = message,
      retryable = retryable,
      cause = cause,
    ),
  )

  private data class CurrentSession(
    val session: EditorSession,
    val snapshot: com.zerostudio.idea.editor.api.document.DocumentSnapshot,
    val sessionState: com.zerostudio.idea.editor.api.session.EditorState,
  )

  private companion object {
    const val STALE_CONTEXT = "editor.selection.stale_context"
    const val EMPTY_DOCUMENT = "editor.selection.empty_document"
    const val EXECUTION_FAILED = "editor.selection.execution_failed"
  }
}
