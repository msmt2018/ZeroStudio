package com.zerostudio.idea.editorcore.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.launch

/**
 * Production Compose editor surface for a bounded document window.
 *
 * The authoritative text and edit history live in [ComposeEditorState]'s EditorDocument.
 * This composable never materializes the entire document and does not embed a Sora View.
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
) {
  val scope = rememberCoroutineScope()

  LaunchedEffect(state) {
    state.open()
  }
  DisposableEffect(state) {
    onDispose { state.close() }
  }

  Box(modifier = modifier.fillMaxSize()) {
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
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val commandPressed = event.isCtrlPressed || event.isMetaPressed
            when {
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
              else -> false
            }
          },
        readOnly = readOnly || state.isReadOnly,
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
