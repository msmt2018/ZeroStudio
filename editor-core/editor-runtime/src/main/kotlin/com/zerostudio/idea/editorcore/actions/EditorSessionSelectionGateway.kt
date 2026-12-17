package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorSelectionSnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Resolves editor-selection operations against the authoritative EditorSession.
 *
 * Session identity, immutable document snapshot, directional selection and the complete editor
 * state fingerprint are validated by the shared action-context resolver. No UI object or document
 * text is retained by this gateway.
 */
class EditorSessionSelectionGateway(
  resolveSession: (sessionId: String) -> com.zerostudio.idea.editor.api.session.EditorSession?,
  isCurrentContext: (ActionContext) -> Boolean = { true },
) : EditorSelectionGateway {
  private val contextResolver = EditorActionSessionContextResolver(resolveSession, isCurrentContext)

  override suspend fun inspect(context: ActionContext): EditorSelectionSnapshot {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return EditorSelectionSnapshot.Unavailable
    return try {
      if (!current.isCurrent()) return EditorSelectionSnapshot.Unavailable
      val cursorSet = current.state.cursor
      val cursor = cursorSet.primary
      EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = current.snapshot.byteLength > 0L,
        hasSelection = cursorSet.cursors.any { !it.isCollapsed },
        entireDocumentSelected = cursorSet.size == 1 &&
          !cursor.isCollapsed &&
          cursor.range.start.byteOffset == 0L &&
          cursor.range.end.byteOffset == current.snapshot.byteLength,
        // Selection and cursor movement remain available in read-only documents.
        canChangeSelection = true,
      )
    } finally {
      current.close()
    }
  }

  override suspend fun execute(
    operation: EditorSelectionOperation,
    context: ActionContext,
  ): ActionResult {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return failure(
        code = STALE_CONTEXT,
        message = "The editor session or selection snapshot is no longer current",
        retryable = true,
      )

    return try {
      if (!current.isCurrent()) {
        return failure(
          code = STALE_CONTEXT,
          message = "The editor changed before the selection action could execute",
          retryable = true,
        )
      }

      val cursorSet = current.state.cursor
      val nextCursors = when (operation) {
        EditorSelectionOperation.SELECT_ALL -> {
          if (current.snapshot.byteLength == 0L) {
            return failure(
              code = EMPTY_DOCUMENT,
              message = "An empty document cannot be selected",
            )
          }
          cursorSet
            .retainPrimary()
            .select(
              id = cursorSet.primaryCursorId,
              anchor = TextOffset(0L),
              active = TextOffset(current.snapshot.byteLength),
            )
        }

        EditorSelectionOperation.CLEAR_SELECTION -> {
          if (cursorSet.cursors.all { it.isCollapsed }) return ActionResult.Success()
          EditorCursorSet(
            cursors = cursorSet.cursors.map { it.collapseToCaret() },
            primaryCursorId = cursorSet.primaryCursorId,
          )
        }
      }

      currentCoroutineContext().ensureActive()
      if (!current.isCurrent()) {
        return failure(
          code = STALE_CONTEXT,
          message = "The editor changed while the selection action was being prepared",
          retryable = true,
        )
      }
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
      current.close()
    }
  }

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
    cause: Throwable? = null,
  ) = ActionResult.Failure(
    ActionFailure(code = code, message = message, retryable = retryable, cause = cause),
  )

  private companion object {
    const val STALE_CONTEXT = "editor.selection.stale_context"
    const val EMPTY_DOCUMENT = "editor.selection.empty_document"
    const val EXECUTION_FAILED = "editor.selection.execution_failed"
  }
}
