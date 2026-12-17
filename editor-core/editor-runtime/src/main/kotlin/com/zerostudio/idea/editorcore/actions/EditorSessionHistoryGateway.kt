package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorHistoryGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorHistoryOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorHistorySnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.document.HistoryOperationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Executes history navigation through the authoritative EditorDocument history owner.
 *
 * This gateway never maintains a second undo stack. Capability inspection reads the document's
 * current history state, while execution revalidates the exact session/context immediately before
 * delegating to EditorDocument.undo/redo. Document history remains the sole mutation authority.
 */
class EditorSessionHistoryGateway(
  resolveSession: (sessionId: String) -> com.zerostudio.idea.editor.api.session.EditorSession?,
  isCurrentContext: (ActionContext) -> Boolean,
) : EditorHistoryGateway {
  private val contextResolver = EditorActionSessionContextResolver(resolveSession, isCurrentContext)

  override suspend fun inspect(context: ActionContext): EditorHistorySnapshot {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return EditorHistorySnapshot.Unavailable
    return try {
      if (!current.isCurrent()) return EditorHistorySnapshot.Unavailable
      EditorHistorySnapshot(
        editorAvailable = true,
        canUndo = current.session.document.canUndo,
        canRedo = current.session.document.canRedo,
      )
    } finally {
      current.close()
    }
  }

  override suspend fun execute(
    operation: EditorHistoryOperation,
    context: ActionContext,
  ): ActionResult {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return failure(
        code = STALE_CONTEXT,
        message = "The editor session or history context is no longer current",
        retryable = true,
      )

    return try {
      if (!current.isCurrent()) {
        return failure(
          code = STALE_CONTEXT,
          message = "The editor changed before the history action could execute",
          retryable = true,
        )
      }
      val available = when (operation) {
        EditorHistoryOperation.UNDO -> current.session.document.canUndo
        EditorHistoryOperation.REDO -> current.session.document.canRedo
      }
      if (!available) {
        return failure(
          code = HISTORY_UNAVAILABLE,
          message = when (operation) {
            EditorHistoryOperation.UNDO -> "There is no edit available to undo"
            EditorHistoryOperation.REDO -> "There is no edit available to redo"
          },
        )
      }

      currentCoroutineContext().ensureActive()
      if (!current.isCurrent()) {
        return failure(
          code = STALE_CONTEXT,
          message = "The editor changed while the history action was being prepared",
          retryable = true,
        )
      }

      val result = when (operation) {
        EditorHistoryOperation.UNDO -> current.session.document.undo()
        EditorHistoryOperation.REDO -> current.session.document.redo()
      }
      when (result) {
        is HistoryOperationResult.Applied -> ActionResult.Success()
        is HistoryOperationResult.Unavailable -> failure(
          code = HISTORY_UNAVAILABLE,
          message = when (operation) {
            EditorHistoryOperation.UNDO -> "Undo is no longer available"
            EditorHistoryOperation.REDO -> "Redo is no longer available"
          },
          retryable = true,
        )
        is HistoryOperationResult.Failed -> failure(
          code = HISTORY_FAILED,
          message = result.cause.message?.takeIf(String::isNotBlank)
            ?: "The document history operation failed",
          retryable = true,
          cause = result.cause,
        )
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (cause: Exception) {
      failure(
        code = HISTORY_FAILED,
        message = cause.message?.takeIf(String::isNotBlank)
          ?: "The document history operation failed",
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
    const val STALE_CONTEXT = "editor.history.stale_context"
    const val HISTORY_UNAVAILABLE = "editor.history.unavailable"
    const val HISTORY_FAILED = "editor.history.failed"
  }
}
