package com.zerostudio.idea.editor.api.command

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange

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
  data class InsertText(val text: CharSequence) : EditorCommand
  data class ReplaceRange(val range: TextRange, val text: CharSequence) : EditorCommand
  data class SetSelections(val offsets: List<Pair<TextOffset, TextOffset>>) : EditorCommand
  data class MoveCursor(val offset: TextOffset, val extendSelection: Boolean = false) : EditorCommand
  data class Custom(val id: String, val arguments: Map<String, String> = emptyMap()) : EditorCommand
}

sealed interface CommandResult {
  data object Applied : CommandResult
  data object NotHandled : CommandResult
  data class Rejected(val reason: String) : CommandResult
  data class Failed(val cause: Throwable) : CommandResult
}

fun interface EditorCommandHandler {
  suspend fun execute(command: EditorCommand): CommandResult
}
