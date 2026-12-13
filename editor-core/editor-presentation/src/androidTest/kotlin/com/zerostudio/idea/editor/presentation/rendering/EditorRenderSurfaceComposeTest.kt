package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorRenderSurfaceComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun editorSurfacePaintsDocumentAndGutterBackgroundsOnComposeCanvas() {
    val frame = EditorDrawFrame(
      documentVersion = DocumentVersion(1),
      visibleRange = TextRange(TextOffset(0), TextOffset(0)),
      viewportWidthPx = 96f,
      viewportHeightPx = 48f,
      gutterWidthPx = 24f,
      backgroundArgb = DOCUMENT_BACKGROUND,
      gutterBackgroundArgb = GUTTER_BACKGROUND,
      lineNumberArgb = 0xff888888.toInt(),
      gutterFontSizePx = 12f,
      gutterHorizontalPaddingPx = 4f,
      gutterMarkerRadiusPx = 3f,
      gutterMarkerGapPx = 2f,
      lines = emptyList(),
    )

    composeRule.setContent {
      EditorRenderSurface(
        frame = frame,
        modifier = Modifier.size(width = 96.dp, height = 48.dp),
      )
    }

    val pixels = composeRule.onRoot().captureToImage().toPixelMap()
    assertEquals(Color(DOCUMENT_BACKGROUND), pixels[30, 20])
    assertEquals(Color(GUTTER_BACKGROUND), pixels[8, 20])
  }

  private companion object {
    const val DOCUMENT_BACKGROUND = 0xff112233.toInt()
    const val GUTTER_BACKGROUND = 0xff445566.toInt()
  }
}
