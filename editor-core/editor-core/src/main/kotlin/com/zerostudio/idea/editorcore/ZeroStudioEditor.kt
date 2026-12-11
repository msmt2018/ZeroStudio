package com.zerostudio.idea.editorcore

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.language.EditorLanguageInputFeatures
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editorcore.compose.ComposeEditor
import com.zerostudio.idea.editorcore.compose.ComposeEditorState

/**
 * Public integration entry for the ZeroStudio Compose editor.
 *
 * The document remains owned by the caller. The returned state owns only its bounded snapshot
 * lease and must be closed when the editor session is disposed.
 */
object EditorCore {
  @JvmStatic
  fun createState(
    document: EditorDocument,
    windowStart: TextOffset = TextOffset(0L),
    windowBytes: Int = ComposeEditorState.DEFAULT_WINDOW_BYTES,
  ): ComposeEditorState = ComposeEditorState(
    document = document,
    windowStart = windowStart,
    windowBytes = windowBytes,
  )
}

/**
 * Embeddable Material 3 Compose editor surface backed by the ZeroStudio document engine.
 *
 * This API intentionally exposes no Sora View, TextMate, Sora Analyzer or Sora highlighting types.
 */
@Composable
fun ZeroStudioEditor(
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
  ComposeEditor(
    state = state,
    modifier = modifier,
    readOnly = readOnly,
    textStyle = textStyle,
    cursorBrush = cursorBrush,
    languageFeatures = languageFeatures,
    tabSize = tabSize,
  )
}
