package com.zerostudio.idea.editorcore.compose

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.editor.api.widget.EditorWidgetConfiguration
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Hosts the real Sora [CodeEditor] widget in Compose.
 *
 * All text editing, rendering, cursor/selection handling, IME integration, keyboard processing,
 * completion components, search, undo/redo and scrolling remain implemented by Sora. This
 * composable only owns Android View creation, configuration synchronization and Compose hosting.
 *
 * The caller owns the editor's language/provider lifecycle. The editor view is disposed by the
 * AndroidView host; do not retain it after [onEditorDisposed].
 *
 * Large documents must be supplied as a bounded Sora Content projection backed by a versioned
 * ZeroStudio document snapshot. Never pass a complete 100 MiB document through [initialText].
 */
@Composable
fun SoraCodeEditor(
  modifier: Modifier = Modifier,
  configuration: EditorWidgetConfiguration = EditorWidgetConfiguration(),
  initialText: CharSequence? = null,
  editorFactory: (Context) -> CodeEditor = { context -> CodeEditor(context) },
  onEditorReady: (CodeEditor) -> Unit = {},
  onEditorDisposed: (CodeEditor) -> Unit = {},
) {
  AndroidView(
    modifier = modifier,
    factory = { context ->
      editorFactory(context).also { editor ->
        if (initialText != null) editor.setText(initialText)
        editor.applyWidgetConfiguration(configuration)
        onEditorReady(editor)
      }
    },
    update = { editor ->
      editor.applyWidgetConfiguration(configuration)
    },
    onRelease = onEditorDisposed,
  )
}

private fun CodeEditor.applyWidgetConfiguration(configuration: EditorWidgetConfiguration) {
  setEditable(configuration.editable)
  setWordwrap(configuration.wordWrap)
  setLineNumberEnabled(configuration.lineNumbers)
  setPinLineNumber(configuration.pinLineNumbers)
  setFirstLineNumberAlwaysVisible(configuration.firstLineNumberAlwaysVisible)
  setHighlightCurrentLine(configuration.highlightCurrentLine)
  setHighlightCurrentBlock(configuration.highlightCurrentBlock)
  setHighlightBracketPair(configuration.highlightBracketPair)
  setTabWidth(configuration.tabWidth)
  setTextSize(configuration.textSizeSp)
  setLineInfoTextSize(configuration.lineNumberTextSizeSp)
  setLineSpacing(configuration.lineSpacingExtraPx, configuration.lineSpacingMultiplier)
  setLigatureEnabled(configuration.ligatures)
  setHorizontalScrollBarEnabled(configuration.horizontalScrollBar)
  setVerticalScrollBarEnabled(configuration.verticalScrollBar)
  setDisplayLnPanel(configuration.displayLineNumberPanel)
  setFontFeatureSettings(configuration.fontFeatureSettings)
  configuration.inputType?.let(::setInputType)
}
