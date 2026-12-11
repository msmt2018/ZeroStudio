package com.zerostudio.idea.editorcore.compose

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.zerostudio.idea.editor.api.widget.EditorWidgetConfiguration
import io.github.rosemoe.sora.widget.CodeEditor
import java.util.WeakHashMap

/**
 * Hosts the real Sora [CodeEditor] widget in Compose.
 *
 * Text editing, rendering, cursor/selection handling, IME integration, keyboard processing,
 * completion components, search, undo/redo and scrolling remain implemented by Sora. This
 * composable owns only Android View hosting and configuration synchronization.
 *
 * This host does not yet provide a bidirectional Sora Content <-> Piece Tree edit transaction
 * bridge. Never use it as a 100 MiB editing path or pass a complete large document through
 * [initialText]. Large-file editing remains gated until version-checked edit propagation,
 * cursor rebasing and history delegation are integrated.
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
  val currentState = rememberUpdatedState(state)
  val currentOnEditorReady = rememberUpdatedState(onEditorReady)
  val currentOnEditorDisposed = rememberUpdatedState(onEditorDisposed)
  val attachedState = remember { mutableStateOf<SoraCodeEditorState?>(null) }

  fun attach(editor: CodeEditor) {
    attachedState.value?.takeIf { it !== currentState.value }?.detach(editor)
    currentState.value.attach(editor)
    attachedState.value = currentState.value
  }

  AndroidView(
    modifier = modifier,
    factory = { context ->
      editorFactory(context).also { editor ->
        if (initialText != null) editor.setText(initialText)
        editor.applyWidgetConfiguration(configuration)
        attach(editor)
        currentOnEditorReady.value(editor)
      }
    },
    update = { editor ->
      editor.applyWidgetConfiguration(configuration)
      attach(editor)
    },
    onRelease = { editor ->
      attachedState.value?.detach(editor)
      attachedState.value = null
      editor.forgetWidgetConfiguration()
      currentOnEditorDisposed.value(editor)
    },
  )
}

/** Creates a lifecycle-aware handle for a [SoraCodeEditor] instance. */
@Composable
fun rememberSoraCodeEditorState(): SoraCodeEditorState = remember { SoraCodeEditorState() }

private object EditorWidgetConfigurationCache {
  val values = WeakHashMap<CodeEditor, EditorWidgetConfiguration>()
}

private fun CodeEditor.applyWidgetConfiguration(configuration: EditorWidgetConfiguration) {
  if (EditorWidgetConfigurationCache.values[this] == configuration) return

  setEditable(configuration.editable)
  setWordwrap(configuration.wordWrap)
  setLineNumberEnabled(configuration.lineNumbers)
  setPinLineNumber(configuration.pinLineNumbers)
  setFirstLineNumberAlwaysVisible(configuration.firstLineNumberAlwaysVisible)
  setHighlightCurrentLine(configuration.highlightCurrentLine)
  setHighlightCurrentBlock(configuration.highlightCurrentBlock)
  setHighlightBracketPair(configuration.highlightBracketPair)
  setBlockLineEnabled(configuration.blockLineEnabled)
  setBlockLineWidth(configuration.blockLineWidthDp)
  setTabWidth(configuration.tabWidth)
  setTextSize(configuration.textSizeSp)
  setLineInfoTextSize(configuration.lineNumberTextSizeSp)
  setLineSpacing(configuration.lineSpacingExtraPx, configuration.lineSpacingMultiplier)
  setTextScaleX(configuration.textScaleX)
  setTextLetterSpacing(configuration.textLetterSpacing)
  setVerticalExtraSpaceFactor(configuration.verticalExtraSpaceFactor)
  setCursorBlinkPeriod(configuration.cursorBlinkPeriodMs)
  setCursorAnimationEnabled(configuration.cursorAnimationEnabled)
  setScalable(configuration.scalable)
  setNonPrintablePaintingFlags(configuration.nonPrintablePaintingFlags)
  setLigatureEnabled(configuration.ligatures)
  setHorizontalScrollBarEnabled(configuration.horizontalScrollBar)
  setVerticalScrollBarEnabled(configuration.verticalScrollBar)
  setDisplayLnPanel(configuration.displayLineNumberPanel)
  setFontFeatureSettings(configuration.fontFeatureSettings)
  setInputType(configuration.inputType)

  EditorWidgetConfigurationCache.values[this] = configuration
}

private fun CodeEditor.forgetWidgetConfiguration() {
  EditorWidgetConfigurationCache.values.remove(this)
}
