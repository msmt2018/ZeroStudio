package com.zerostudio.idea.editorcore.compose

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.editor.api.widget.EditorWidgetConfiguration
import io.github.rosemoe.sora.widget.CodeEditor

/**
 * Hosts the real Sora [CodeEditor] widget in Compose.
 *
 * Text editing, rendering, cursor/selection handling, IME integration, keyboard processing,
 * completion components, search, undo/redo and scrolling remain implemented by Sora. This
 * composable owns only Android View hosting and configuration synchronization.
 *
 * Large documents must be supplied as a bounded Sora Content projection backed by a versioned
 * ZeroStudio document snapshot. Never pass a complete 100 MiB document through [initialText].
 */
@Composable
fun SoraCodeEditor(
  modifier: Modifier = Modifier,
  state: SoraCodeEditorState = rememberSoraCodeEditorState(),
  configuration: EditorWidgetConfiguration = EditorWidgetConfiguration(),
  initialText: CharSequence? = null,
  editorFactory: (Context) -> CodeEditor = { context -> CodeEditor(context) },
  onEditorReady: (CodeEditor) -> Unit = {},
  onEditorDisposed: (CodeEditor) -> Unit = {},
) {
  val currentOnEditorReady = rememberUpdatedState(onEditorReady)
  val currentOnEditorDisposed = rememberUpdatedState(onEditorDisposed)

  AndroidView(
    modifier = modifier,
    factory = { context ->
      editorFactory(context).also { editor ->
        if (initialText != null) editor.setText(initialText)
        editor.applyWidgetConfiguration(configuration)
        state.attach(editor)
        currentOnEditorReady.value(editor)
      }
    },
    update = { editor ->
      editor.applyWidgetConfiguration(configuration)
      state.attach(editor)
    },
    onRelease = { editor ->
      state.detach(editor)
      currentOnEditorDisposed.value(editor)
    },
  )
}

/** Creates a lifecycle-aware handle for a [SoraCodeEditor] instance. */
@Composable
fun rememberSoraCodeEditorState(): SoraCodeEditorState = remember { SoraCodeEditorState() }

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
