package com.zerostudio.idea.editor.api.command

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** Additional typed commands; implementations remain independent of Compose and Android Views. */
sealed interface AdvancedEditorCommand : EditorCommand {
  data object DeleteWordBackward : AdvancedEditorCommand
  data object DeleteWordForward : AdvancedEditorCommand
  data object MoveWordLeft : AdvancedEditorCommand
  data object MoveWordRight : AdvancedEditorCommand
  data object MoveLineStart : AdvancedEditorCommand
  data object MoveLineEnd : AdvancedEditorCommand
  data object MoveDocumentStart : AdvancedEditorCommand
  data object MoveDocumentEnd : AdvancedEditorCommand
  data object SelectWord : AdvancedEditorCommand
  data object SelectLine : AdvancedEditorCommand
  data object ExpandSelection : AdvancedEditorCommand
  data object ShrinkSelection : AdvancedEditorCommand
  data object AddCursorAbove : AdvancedEditorCommand
  data object AddCursorBelow : AdvancedEditorCommand
  data object SelectNextOccurrence : AdvancedEditorCommand
  data object SelectAllOccurrences : AdvancedEditorCommand
  data object ToggleBlockComment : AdvancedEditorCommand
  data object JoinLines : AdvancedEditorCommand
  data object SplitLine : AdvancedEditorCommand
  data object SortSelectedLines : AdvancedEditorCommand
  data object UniqueSelectedLines : AdvancedEditorCommand
  data object MoveToMatchingBracket : AdvancedEditorCommand
  data object SelectToMatchingBracket : AdvancedEditorCommand
  data object TriggerCompletion : AdvancedEditorCommand
  data object TriggerSignatureHelp : AdvancedEditorCommand
  data object TriggerQuickFix : AdvancedEditorCommand
  data object TriggerParameterHints : AdvancedEditorCommand
  data class InsertSnippet(val snippetId: String) : AdvancedEditorCommand
  /** Snapshots mutable text before the command can cross an asynchronous dispatch boundary. */
  class ReplaceSelections(text: CharSequence) : AdvancedEditorCommand {
    val text: CharSequence = text.toString()

    operator fun component1(): CharSequence = text

    fun copy(text: CharSequence = this.text): ReplaceSelections = ReplaceSelections(text)

    override fun equals(other: Any?): Boolean =
      other is ReplaceSelections && text == other.text

    override fun hashCode(): Int = text.hashCode()

    override fun toString(): String = "ReplaceSelections(text=$text)"
  }
  data class SelectRange(val range: TextRange, val additive: Boolean = false) : AdvancedEditorCommand
  /** Adds a secondary caret at a document byte offset; the session allocates a stable cursor ID. */
  data class AddCursorAt(val offset: TextOffset, val makePrimary: Boolean = false) : AdvancedEditorCommand

  @Deprecated("Use AddCursorAt or EditorCommand.AddCursor with an explicit stable ID")
  data class AddCursor(val offset: TextOffset) : AdvancedEditorCommand
  /**
   * The argument list is structurally snapshotted and exposed as read-only. Argument objects are
   * intentionally not deep-copied because their types are owned by the LSP extension contract.
   */
  class ExecuteLspCommand(commandId: String, arguments: List<Any?> = emptyList()) : AdvancedEditorCommand {
    val commandId: String = commandId
    val arguments: List<Any?> = Collections.unmodifiableList(ArrayList(arguments))

    operator fun component1(): String = commandId
    operator fun component2(): List<Any?> = arguments

    fun copy(
      commandId: String = this.commandId,
      arguments: List<Any?> = this.arguments,
    ): ExecuteLspCommand = ExecuteLspCommand(commandId, arguments)

    override fun equals(other: Any?): Boolean =
      other is ExecuteLspCommand &&
        commandId == other.commandId &&
        arguments == other.arguments

    override fun hashCode(): Int = 31 * commandId.hashCode() + arguments.hashCode()

    override fun toString(): String =
      "ExecuteLspCommand(commandId=$commandId, arguments=$arguments)"
  }
}
