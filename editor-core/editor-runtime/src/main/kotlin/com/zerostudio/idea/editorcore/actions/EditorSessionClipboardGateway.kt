package com.zerostudio.idea.editorcore.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardSnapshot
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.editor.api.command.AdvancedEditorCommand
import com.zerostudio.idea.editor.api.command.CommandResult
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Executes Copy/Cut/Paste against the authoritative EditorSession and an injected host clipboard.
 *
 * All document text is read from a version-pinned snapshot through bounded reads. Multi-cursor
 * selections are coalesced using the public cursor model and copied in document order. Cut and
 * Paste delegate to EditorSession commands, so document mutation, history and cursor restoration
 * remain owned by the session/document transaction pipeline.
 */
class EditorSessionClipboardGateway(
  resolveSession: (sessionId: String) -> com.zerostudio.idea.editor.api.session.EditorSession?,
  isCurrentContext: (ActionContext) -> Boolean,
  private val clipboard: EditorClipboardPort,
  private val maxClipboardBytes: Int = DEFAULT_MAX_CLIPBOARD_BYTES,
) : EditorTextClipboardGateway {
  private val contextResolver = EditorActionSessionContextResolver(resolveSession, isCurrentContext)

  init {
    require(maxClipboardBytes in 1..MAX_ALLOWED_CLIPBOARD_BYTES) {
      "maxClipboardBytes must be between 1 and $MAX_ALLOWED_CLIPBOARD_BYTES"
    }
  }

  override suspend fun inspect(context: ActionContext): EditorTextClipboardSnapshot {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return EditorTextClipboardSnapshot.Unavailable
    return try {
      if (!current.isCurrent()) return EditorTextClipboardSnapshot.Unavailable

      val selections = selectedRanges(current.state.cursor)
      val copyText = if (selections.isEmpty()) null else readSelectedText(current, selections)
      val editable = !current.snapshot.metadata.isReadOnly && !current.state.configuration.readOnly
      val clipboardText = try {
        clipboard.readPlainText(maxClipboardBytes)
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        null
      }

      if (!current.isCurrent()) return EditorTextClipboardSnapshot.Unavailable
      val clipboardBytes = clipboardText?.let(::utf8ByteLength)
      EditorTextClipboardSnapshot(
        editorAvailable = true,
        editable = editable,
        canCopy = copyText != null,
        canCut = editable && copyText != null,
        canPaste = editable && clipboardBytes != null &&
          clipboardBytes in 1L..maxClipboardBytes.toLong(),
      )
    } finally {
      current.close()
    }
  }

  override suspend fun execute(
    operation: EditorTextClipboardOperation,
    context: ActionContext,
  ): ActionResult {
    currentCoroutineContext().ensureActive()
    val current = contextResolver.resolve(context)
      ?: return failure(
        code = STALE_CONTEXT,
        message = "The editor session or action context is no longer current",
        retryable = true,
      )

    return try {
      if (!current.isCurrent()) {
        return failure(
          code = STALE_CONTEXT,
          message = "The editor changed before the clipboard action could execute",
          retryable = true,
        )
      }

      val editable = !current.snapshot.metadata.isReadOnly && !current.state.configuration.readOnly
      when (operation) {
        EditorTextClipboardOperation.COPY -> {
          val text = readSelectedText(current, selectedRanges(current.state.cursor))
            ?: return failure(
              code = SELECTION_UNAVAILABLE,
              message = "The current selection is empty or exceeds the clipboard byte budget",
            )
          if (!current.ensureCurrent()) {
            return failure(STALE_CONTEXT, "The editor changed before the clipboard could be updated", true)
          }
          clipboard.writePlainText(text)
          ActionResult.Success()
        }

        EditorTextClipboardOperation.CUT -> {
          if (!editable) {
            return failure(READ_ONLY, "The current document is read-only")
          }
          val text = readSelectedText(current, selectedRanges(current.state.cursor))
            ?: return failure(
              code = SELECTION_UNAVAILABLE,
              message = "The current selection is empty or exceeds the clipboard byte budget",
            )
          if (!current.ensureCurrent()) {
            return failure(STALE_CONTEXT, "The editor changed before the clipboard could be updated", true)
          }
          // Publish the clipboard value before deletion: a clipboard failure must never lose text.
          clipboard.writePlainText(text)
          if (!current.ensureCurrent()) {
            return failure(STALE_CONTEXT, "The editor changed before the cut could be committed", true)
          }
          commandResult(
            current.session.execute(AdvancedEditorCommand.ReplaceSelections("")),
            "The selected text could not be cut",
          )
        }

        EditorTextClipboardOperation.PASTE -> {
          if (!editable) return failure(READ_ONLY, "The current document is read-only")
          val text = clipboard.readPlainText(maxClipboardBytes)
            ?: return failure(CLIPBOARD_TEXT_UNAVAILABLE, "The clipboard does not contain plain text")
          val bytes = utf8ByteLength(text)
          if (bytes == null || bytes > maxClipboardBytes.toLong()) {
            return failure(CLIPBOARD_TEXT_TOO_LARGE, "Clipboard text exceeds the configured byte budget")
          }
          if (text.isEmpty()) {
            return failure(CLIPBOARD_TEXT_EMPTY, "The clipboard contains no text to paste")
          }
          if (!current.ensureCurrent()) {
            return failure(STALE_CONTEXT, "The editor changed before the paste could be committed", true)
          }
          commandResult(
            current.session.execute(AdvancedEditorCommand.ReplaceSelections(text)),
            "The clipboard text could not be pasted",
          )
        }
      }
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (cause: Exception) {
      failure(
        code = EXECUTION_FAILED,
        message = cause.message?.takeIf(String::isNotBlank)
          ?: "The clipboard action could not be completed",
        retryable = true,
        cause = cause,
      )
    } finally {
      current.close()
    }
  }

  private suspend fun readSelectedText(
    current: ResolvedEditorActionSession,
    ranges: List<TextRange>,
  ): String? {
    if (ranges.isEmpty()) return null
    val output = StringBuilder()
    var consumedBytes = 0L

    ranges.forEachIndexed { index, range ->
      currentCoroutineContext().ensureActive()
      if (range.start.byteOffset < 0L || range.end.byteOffset > current.snapshot.byteLength) {
        return null
      }
      if (index > 0) {
        if (consumedBytes >= maxClipboardBytes.toLong()) return null
        output.append('\n')
        consumedBytes++
      }
      val remaining = maxClipboardBytes.toLong() - consumedBytes
      if (remaining <= 0L) return null
      val readLimit = minOf(remaining + 1L, Int.MAX_VALUE.toLong()).toInt()
      val chunk = current.snapshot.readBounded(range, readLimit)
      if (!chunk.isComplete || chunk.range.start != range.start || chunk.range.end != range.end) {
        return null
      }
      val chunkBytes = utf8ByteLength(chunk.text) ?: return null
      if (chunkBytes > remaining) return null
      output.append(chunk.text)
      consumedBytes = Math.addExact(consumedBytes, chunkBytes)
    }
    return output.toString()
  }

  private fun selectedRanges(cursorSet: EditorCursorSet): List<TextRange> =
    cursorSet.coalescedForEditing().cursors
      .asSequence()
      .filterNot { it.isCollapsed }
      .map { it.range }
      .toList()

  private fun commandResult(result: CommandResult, fallbackMessage: String): ActionResult =
    when (result) {
      CommandResult.Applied -> ActionResult.Success()
      CommandResult.NotHandled -> failure(
        code = COMMAND_NOT_HANDLED,
        message = "The editor session does not handle selection replacement",
      )
      is CommandResult.Rejected -> failure(COMMAND_REJECTED, result.reason)
      is CommandResult.Failed -> failure(
        code = COMMAND_FAILED,
        message = result.cause.message?.takeIf(String::isNotBlank) ?: fallbackMessage,
        retryable = true,
        cause = result.cause,
      )
    }

  private suspend fun ResolvedEditorActionSession.ensureCurrent(): Boolean {
    currentCoroutineContext().ensureActive()
    return isCurrent()
  }

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
    cause: Throwable? = null,
  ) = ActionResult.Failure(
    ActionFailure(code = code, message = message, retryable = retryable, cause = cause),
  )

  companion object {
    const val DEFAULT_MAX_CLIPBOARD_BYTES = 256 * 1024
    const val MAX_ALLOWED_CLIPBOARD_BYTES = 512 * 1024

    private const val STALE_CONTEXT = "editor.clipboard.stale_context"
    private const val SELECTION_UNAVAILABLE = "editor.clipboard.selection_unavailable"
    private const val READ_ONLY = "editor.clipboard.read_only"
    private const val CLIPBOARD_TEXT_UNAVAILABLE = "editor.clipboard.text_unavailable"
    private const val CLIPBOARD_TEXT_EMPTY = "editor.clipboard.text_empty"
    private const val CLIPBOARD_TEXT_TOO_LARGE = "editor.clipboard.text_too_large"
    private const val COMMAND_NOT_HANDLED = "editor.clipboard.command_not_handled"
    private const val COMMAND_REJECTED = "editor.clipboard.command_rejected"
    private const val COMMAND_FAILED = "editor.clipboard.command_failed"
    private const val EXECUTION_FAILED = "editor.clipboard.execution_failed"

    /**
     * Counts UTF-8 bytes without allocating an encoded copy. Unpaired UTF-16 surrogates are
     * rejected instead of being silently replaced by a charset encoder.
     */
    internal fun utf8ByteLength(text: String): Long? {
      var bytes = 0L
      var index = 0
      while (index < text.length) {
        val char = text[index]
        val width = when {
          char.code <= 0x7f -> 1
          char.code <= 0x7ff -> 2
          Character.isHighSurrogate(char) -> {
            if (index + 1 >= text.length || !Character.isLowSurrogate(text[index + 1])) return null
            index++
            4
          }
          Character.isLowSurrogate(char) -> return null
          else -> 3
        }
        bytes = Math.addExact(bytes, width.toLong())
        index++
      }
      return bytes
    }
  }
}
