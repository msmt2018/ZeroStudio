package com.zerostudio.idea.editorcore.compose

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Lifecycle-aware access to the actual Sora CodeEditor hosted by [SoraCodeEditor].
 *
 * This state is a handle, not a second editing model. All operations delegate directly to Sora.
 * The [editor] reference is valid only while the Compose host is attached.
 */
class SoraCodeEditorState internal constructor() {
  var editor: CodeEditor? by mutableStateOf<CodeEditor?>(null)
    private set

  internal fun attach(value: CodeEditor) {
    val current = editor
    check(current == null || current === value) {
      "SoraCodeEditorState cannot be attached to two editor Views at once"
    }
    editor = value
  }

  internal fun detach(value: CodeEditor) {
    if (editor === value) editor = null
  }

  fun requireEditor(): CodeEditor =
    checkNotNull(editor) { "SoraCodeEditor is not currently attached to the Compose hierarchy" }

  fun requestFocus() = requireEditor().requestFocus()

  fun clearFocus() = requireEditor().clearFocus()

  fun setText(text: CharSequence) = requireEditor().setText(text)

  fun insertText(text: String, selectionOffset: Int = text.length) =
    requireEditor().insertText(text, selectionOffset)

  fun setSelection(line: Int, column: Int) =
    requireEditor().setSelection(line, column)

  fun selectAll() = requireEditor().selectAll()

  fun undo() = requireEditor().undo()

  fun redo() = requireEditor().redo()

  fun canUndo(): Boolean = requireEditor().canUndo()

  fun canRedo(): Boolean = requireEditor().canRedo()

  fun setLanguage(language: Language?) = requireEditor().setEditorLanguage(language)
}
