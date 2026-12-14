package com.zerostudio.idea.editorcore.actions

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ClipDescription
import android.content.Context
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardSnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditApplyResult
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorMode
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.session.EditorSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Android clipboard adapter for the platform-neutral Core clipboard provider.
 *
 * Every operation revalidates the session, document revision and primary cursor endpoints.
 * Clipboard text is bounded to avoid turning a large-file selection into an unbounded allocation:
 * the Android clipboard contract requires a materialized CharSequence, so larger selections are
 * rejected explicitly rather than silently truncating or allocating the whole document.
 */
internal class EditorSessionClipboardGateway(
  context: Context,
  private val resolveSession: (String) -> EditorSession?,
  private val mainDispatcher: CoroutineDispatcher,
) : EditorTextClipboardGateway {
  private val applicationContext = context.applicationContext ?: context
  private val clipboardManager =
    applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager

  override suspend fun inspect(context: ActionContext): EditorTextClipboardSnapshot =
    withContext(mainDispatcher) {
      val current = openCurrent(context)
        ?: return@withContext EditorTextClipboardSnapshot.Unavailable
      try {
        val primary = current.session.stateFlow.value.cursor.primary
        val selected = !primary.isCollapsed
        val editable = !isReadOnly(current)
        EditorTextClipboardSnapshot(
          editorAvailable = true,
          editable = editable,
          canCopy = selected,
          canCut = selected && editable,
          canPaste = editable && hasPlainTextClipboard(),
        )
      } finally {
        current.snapshot.close()
      }
    }

  override suspend fun execute(
    operation: EditorTextClipboardOperation,
    context: ActionContext,
  ): ActionResult = withContext(mainDispatcher) {
    when (operation) {
      EditorTextClipboardOperation.COPY -> copyOrCut(context, cut = false)
      EditorTextClipboardOperation.CUT -> copyOrCut(context, cut = true)
      EditorTextClipboardOperation.PASTE -> paste(context)
    }
  }

  private suspend fun copyOrCut(context: ActionContext, cut: Boolean): ActionResult {
    val manager = clipboardManager ?: return failure(
      "editor.clipboard.unavailable",
      "The system clipboard service is unavailable",
      retryable = true,
    )
    val current = openCurrent(context) ?: return staleContext()
    try {
      val range = selectionRange(context)
      if (range.isEmpty) return failure(
        "editor.clipboard.selection_empty",
        "There is no selected text to copy",
      )
      if (range.length > MAX_CLIPBOARD_BYTES) return tooLarge()
      val text = readRange(current.snapshot, range)
      manager.setPrimaryClip(ClipData.newPlainText("ZeroStudio editor selection", text))
      if (!cut) return ActionResult.Success()
      return applyEdit(
        session = current.session,
        expectedVersion = current.snapshot.version,
        range = range,
        replacement = "",
        label = "Cut",
      )
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      return failure(
        "editor.clipboard.operation_failed",
        failure.message?.takeIf(String::isNotBlank) ?: "The clipboard operation failed",
        retryable = true,
        cause = failure,
      )
    } finally {
      current.snapshot.close()
    }
  }

  private suspend fun paste(context: ActionContext): ActionResult {
    val manager = clipboardManager ?: return failure(
      "editor.clipboard.unavailable",
      "The system clipboard service is unavailable",
      retryable = true,
    )
    val current = openCurrent(context) ?: return staleContext()
    try {
      val item = manager.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
        ?: return failure("editor.clipboard.empty", "The clipboard has no text to paste")
      val text = item.coerceToText(applicationContext)?.toString()
        ?: return failure("editor.clipboard.not_text", "The clipboard content is not text")
      if (text.isEmpty()) return ActionResult.Success()
      if (text.length.toLong() > MAX_CLIPBOARD_BYTES) return tooLarge()
      val utf8Size = text.toByteArray(Charsets.UTF_8).size
      if (utf8Size.toLong() > MAX_CLIPBOARD_BYTES) return tooLarge()
      val range = selectionRange(context)
      return applyEdit(
        session = current.session,
        expectedVersion = current.snapshot.version,
        range = range,
        replacement = text,
        label = "Paste",
      )
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (failure: Exception) {
      return failure(
        "editor.clipboard.paste_failed",
        failure.message?.takeIf(String::isNotBlank) ?: "Pasting clipboard text failed",
        retryable = true,
        cause = failure,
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

  private fun selectionRange(context: ActionContext): TextRange {
    val selection = requireNotNull(context.selection)
    return TextRange(
      TextOffset(selection.startByteOffset),
      TextOffset(selection.endByteOffset),
    )
  }

  private suspend fun readRange(snapshot: DocumentSnapshot, range: TextRange): String {
    val output = StringBuilder()
    var offset = range.start.byteOffset
    while (offset < range.end.byteOffset) {
      val remaining = range.end.byteOffset - offset
      val limit = minOf(READ_CHUNK_BYTES.toLong(), remaining).toInt()
      val chunk = snapshot.readBounded(
        range = TextRange(TextOffset(offset), range.end),
        maxBytes = limit,
      )
      val nextOffset = chunk.range.end.byteOffset
      check(chunk.range.start.byteOffset == offset && nextOffset > offset &&
        nextOffset <= range.end.byteOffset
      ) { "Document snapshot did not make valid forward progress while reading selection" }
      output.append(chunk.text)
      offset = nextOffset
    }
    return output.toString()
  }

  private suspend fun applyEdit(
    session: EditorSession,
    expectedVersion: DocumentVersion,
    range: TextRange,
    replacement: String,
    label: String,
  ): ActionResult = when (
    val result = session.document.apply(
      EditTransaction(
        expectedVersion = expectedVersion,
        edits = listOf(TextEdit(range, replacement)),
        label = label,
        origin = EditOrigin.USER,
      ),
    )
  ) {
    is EditApplyResult.Applied -> ActionResult.Success()
    is EditApplyResult.VersionConflict -> failure(
      "editor.clipboard.document_changed",
      "The document changed before the clipboard edit could be applied",
      retryable = true,
    )
    is EditApplyResult.Rejected -> failure(
      "editor.clipboard.edit_rejected",
      result.reason,
    )
    is EditApplyResult.Failed -> failure(
      "editor.clipboard.edit_failed",
      result.cause.message?.takeIf(String::isNotBlank) ?: "The document edit failed",
      retryable = true,
      cause = result.cause,
    )
  }

  private fun hasPlainTextClipboard(): Boolean {
    val clip = try {
      clipboardManager?.primaryClip
    } catch (_: SecurityException) {
      null
    } ?: return false
    if (clip.itemCount == 0) return false
    val description = clip.description
    val textMime = description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) ||
      description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
    if (!textMime) return false
    val item = clip.getItemAt(0)
    return !item.text.isNullOrEmpty() || !item.htmlText.isNullOrEmpty()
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

  private fun staleContext() = failure(
    "editor.clipboard.context_stale",
    "The editor session, document or selection context is no longer current",
    retryable = true,
  )

  private fun tooLarge() = failure(
    "editor.clipboard.selection_too_large",
    "Clipboard text exceeds the 4 MiB safety limit",
  )

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
    cause: Throwable? = null,
  ) = ActionResult.Failure(ActionFailure(code, message, retryable, cause))

  private companion object {
    const val READ_CHUNK_BYTES = 128 * 1024
    const val MAX_CLIPBOARD_BYTES = 4L * 1024L * 1024L
  }
}
