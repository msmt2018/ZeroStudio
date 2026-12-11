package com.zerostudio.idea.editorcore.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.language.EditorLanguageInputFeatures
import kotlinx.coroutines.launch

/**
 * Production Compose editor surface for a bounded document window.
 *
 * The authoritative text and edit history live in [ComposeEditorState]'s EditorDocument.
 * This composable never materializes the entire document and does not embed a Sora View.
 * Language input behavior is consumed through the platform-neutral editor-api contract; Sora's
 * renderer, input pipeline, analyzer and syntax-highlighting engines are not used.
 */
@Composable
fun ComposeEditor(
  state: ComposeEditorState,
  modifier: Modifier = Modifier,
  readOnly: Boolean = false,
  textStyle: TextStyle = TextStyle(
    color = Color.Unspecified,
    fontSize = 14.sp,
    fontFamily = FontFamily.Monospace,
    lineHeight = 20.sp,
  ),
  cursorBrush: SolidColor = SolidColor(Color.Black),
  languageFeatures: EditorLanguageInputFeatures? = null,
  tabSize: Int = 4,
) {
  require(tabSize in 1..16) { "tabSize must be between 1 and 16" }
  val scope = rememberCoroutineScope()
  val effectiveReadOnly = readOnly || state.isReadOnly

  LaunchedEffect(state) {
    state.open()
  }
  DisposableEffect(state) {
    onDispose { state.close() }
  }

  Surface(
    modifier = modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (state.isLoaded) {
      BasicTextField(
        value = state.value,
        onValueChange = { next ->
          state.updateValue(next)
          scope.launch { state.commitPendingChanges() }
        },
        modifier = Modifier
          .fillMaxSize()
          .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) {
              return@onPreviewKeyEvent false
            }
            val commandPressed = event.isCtrlPressed || event.isMetaPressed
            when {
              commandPressed && event.key == Key.Home -> {
                scope.launch { state.moveToDocumentStart() }
                true
              }
              commandPressed && event.key == Key.End -> {
                scope.launch { state.moveToDocumentEnd() }
                true
              }
              event.key == Key.DirectionRight && state.value.selection.collapsed &&
                state.value.selection.end == state.value.text.length && state.hasNextWindow -> {
                scope.launch { state.moveToNextWindow(cursorUtf16 = 0) }
                true
              }
              event.key == Key.DirectionLeft && state.value.selection.collapsed &&
                state.value.selection.start == 0 && state.hasPreviousWindow -> {
                scope.launch { state.moveToPreviousWindow() }
                true
              }
              event.key == Key.Backspace && state.value.selection.collapsed &&
                state.value.selection.start == 0 && state.hasPreviousWindow -> {
                scope.launch {
                  state.moveToPreviousWindow()
                  state.deletePreviousCharacterAtCursor()
                }
                true
              }
              event.key == Key.Delete && state.value.selection.collapsed &&
                state.value.selection.end == state.value.text.length && state.hasNextWindow -> {
                scope.launch {
                  state.moveToNextWindow(cursorUtf16 = 0)
                  state.deleteNextCharacterAtCursor()
                }
                true
              }
              event.key == Key.PageUp && state.hasPreviousWindow -> {
                scope.launch { state.moveToPreviousWindow() }
                true
              }
              event.key == Key.PageDown && state.hasNextWindow -> {
                scope.launch { state.moveToNextWindow() }
                true
              }
              effectiveReadOnly -> false
              commandPressed && event.key == Key.Z && event.isShiftPressed -> {
                scope.launch { state.redo() }
                true
              }
              commandPressed && event.key == Key.Z -> {
                scope.launch { state.undo() }
                true
              }
              commandPressed && event.key == Key.Y -> {
                scope.launch { state.redo() }
                true
              }
              !commandPressed && !event.isShiftPressed && event.key == Key.Enter -> {
                val current = state.value
                if (!current.selection.collapsed) {
                  false
                } else {
                  val newline = languageFeatures?.newlineEdit(
                    windowText = current.text,
                    cursorUtf16 = current.selection.start,
                    tabSize = tabSize,
                  )
                  if (newline == null) {
                    false
                  } else {
                    scope.launch {
                      state.replaceSelection(newline.text, newline.cursorUtf16Offset)
                    }
                    true
                  }
                }
              }
              !commandPressed && event.key == Key.Tab -> {
                val indent = if (languageFeatures?.usesTabs == true) {
                  "\t"
                } else {
                  " ".repeat(tabSize)
                }
                scope.launch { state.replaceSelection(indent) }
                true
              }
              else -> false
            }
          },
        readOnly = effectiveReadOnly,
        textStyle = textStyle,
        cursorBrush = cursorBrush,
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.Text,
          autoCorrectEnabled = false,
        ),
      )
      }
    }
  }
}
