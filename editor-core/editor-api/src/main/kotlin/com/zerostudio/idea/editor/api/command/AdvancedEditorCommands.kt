package com.zerostudio.idea.editor.api.command

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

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
  data class ReplaceSelections(val text: CharSequence) : AdvancedEditorCommand
  data class SelectRange(val range: TextRange, val additive: Boolean = false) : AdvancedEditorCommand
  /** Adds a secondary caret at a document byte offset; the session allocates a stable cursor ID. */
  data class AddCursorAt(val offset: TextOffset, val makePrimary: Boolean = false) : AdvancedEditorCommand

  @Deprecated("Use AddCursorAt or EditorCommand.AddCursor with an explicit stable ID")
  data class AddCursor(val offset: TextOffset) : AdvancedEditorCommand
  data class ExecuteLspCommand(val commandId: String, val arguments: List<Any?> = emptyList()) : AdvancedEditorCommand
}
