package com.zerostudio.idea.editor.api.command

import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.EditorCursorSet
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections
import java.util.LinkedHashMap

sealed interface EditorCommand {
  data object Undo : EditorCommand
  data object Redo : EditorCommand
  data object SelectAll : EditorCommand
  data object Copy : EditorCommand
  data object Cut : EditorCommand
  data object Paste : EditorCommand
  data object DeleteBackward : EditorCommand
  data object DeleteForward : EditorCommand
  data object DuplicateLine : EditorCommand
  data object MoveLineUp : EditorCommand
  data object MoveLineDown : EditorCommand
  data object ToggleLineComment : EditorCommand
  data object Indent : EditorCommand
  data object Outdent : EditorCommand
  data object FormatDocument : EditorCommand
  data object FormatSelection : EditorCommand
  data object Find : EditorCommand
  data object Replace : EditorCommand
  data object GoToLine : EditorCommand
  data object ToggleFold : EditorCommand
  data object FoldAll : EditorCommand
  data object UnfoldAll : EditorCommand
  /**
   * Text is snapshotted to [String] at construction so a mutable CharSequence cannot change a
   * command after it has been queued for asynchronous execution.
   */
  class InsertText(text: CharSequence) : EditorCommand {
    val text: CharSequence = text.toString()

    operator fun component1(): CharSequence = text

    fun copy(text: CharSequence = this.text): InsertText = InsertText(text)

    override fun equals(other: Any?): Boolean =
      other is InsertText && text == other.text

    override fun hashCode(): Int = text.hashCode()

    override fun toString(): String = "InsertText(text=$text)"
  }

  /** See [InsertText] for the immutable text-payload contract. */
  class ReplaceRange(val range: TextRange, text: CharSequence) : EditorCommand {
    val text: CharSequence = text.toString()

    operator fun component1(): TextRange = range
    operator fun component2(): CharSequence = text

    fun copy(
      range: TextRange = this.range,
      text: CharSequence = this.text,
    ): ReplaceRange = ReplaceRange(range, text)

    override fun equals(other: Any?): Boolean =
      other is ReplaceRange && range == other.range && text == other.text

    override fun hashCode(): Int = 31 * range.hashCode() + text.hashCode()

    override fun toString(): String = "ReplaceRange(range=$range, text=$text)"
  }
  /** Atomically replaces all active cursors, including the primary cursor identity. */
  data class SetCursorSet(val cursors: EditorCursorSet) : EditorCommand
  /** Adds a stable-ID caret/selection without disturbing existing cursor identities. */
  data class AddCursor(val cursor: EditorCursor, val makePrimary: Boolean = false) : EditorCommand
  data class RemoveCursor(val cursorId: EditorCursorId) : EditorCommand
  data class SetPrimaryCursor(val cursorId: EditorCursorId) : EditorCommand
  data object RemoveSecondaryCursors : EditorCommand

  @Deprecated("Use SetCursorSet")
  class SetSelections(offsets: List<Pair<TextOffset, TextOffset>>) : EditorCommand {
    val offsets: List<Pair<TextOffset, TextOffset>> =
      Collections.unmodifiableList(ArrayList(offsets))

    operator fun component1(): List<Pair<TextOffset, TextOffset>> = offsets

    fun copy(offsets: List<Pair<TextOffset, TextOffset>> = this.offsets): SetSelections =
      SetSelections(offsets)

    override fun equals(other: Any?): Boolean =
      other is SetSelections && offsets == other.offsets

    override fun hashCode(): Int = offsets.hashCode()

    override fun toString(): String = "SetSelections(offsets=$offsets)"
  }

  data class MoveCursor(val offset: TextOffset, val extendSelection: Boolean = false) : EditorCommand

  /** Custom arguments are copied so later caller mutations cannot alter a queued command. */
  class Custom(id: String, arguments: Map<String, String> = emptyMap()) : EditorCommand {
    val id: String = id
    val arguments: Map<String, String> =
      Collections.unmodifiableMap(LinkedHashMap(arguments))

    operator fun component1(): String = id
    operator fun component2(): Map<String, String> = arguments

    fun copy(
      id: String = this.id,
      arguments: Map<String, String> = this.arguments,
    ): Custom = Custom(id, arguments)

    override fun equals(other: Any?): Boolean =
      other is Custom && id == other.id && arguments == other.arguments

    override fun hashCode(): Int = 31 * id.hashCode() + arguments.hashCode()

    override fun toString(): String = "Custom(id=$id, arguments=$arguments)"
  }
}

/**
 * Terminal or continuation outcome of one command handler.
 *
 * [NotHandled] is the only result that permits an ordered [EditorCommandHandlerChain] to invoke
 * the next handler. [Applied], [Rejected] and [Failed] are terminal and are returned unchanged.
 * [Failed] represents an ordinary execution failure reported as a value; coroutine cancellation
 * and exceptions thrown by a handler are propagated as exceptions and must not be wrapped here.
 */
sealed interface CommandResult {
  /** The handler completed the command's requested operation. */
  data object Applied : CommandResult

  /** The handler does not support this command; ordered dispatch may continue. */
  data object NotHandled : CommandResult

  /** The handler understood the command but could not apply it under the current constraints. */
  data class Rejected(val reason: String) : CommandResult

  /** The handler encountered an execution failure and chose to report it as a result value. */
  data class Failed(val cause: Throwable) : CommandResult
}

/**
 * Executes one command in the handler's own execution context.
 *
 * Implementations must not swallow coroutine cancellation. A document-mutating handler must
 * express its mutation through the version-checked [com.zerostudio.idea.editor.api.document.EditorDocument.apply]
 * transaction boundary; it must not report [CommandResult.Applied] before the transaction commits.
 * Undo and redo commands must use the document's authoritative history operations rather than
 * maintaining a parallel command-local history.
 */
fun interface EditorCommandHandler {
  suspend fun execute(command: EditorCommand): CommandResult
}
