package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class EditorRenderSurfaceComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun paintsThePublishedFrameBackgroundAndRecomposesForTheNextFrame() {
    val frameState = mutableStateOf(frame(background = 0xff123456.toInt()))
    composeRule.setContent {
      EditorRenderSurface(
        frame = frameState.value,
        modifier = fixedSurfaceModifier(),
      )
    }
    composeRule.waitForIdle()

    val firstImage = composeRule.onRoot().captureToImage()
    assertEquals(Color(0xff123456), firstImage.toPixelMap()[4, 4])

    composeRule.runOnIdle {
      frameState.value = frame(background = 0xff654321.toInt(), generation = 2L)
    }
    composeRule.waitForIdle()

    val secondImage = composeRule.onRoot().captureToImage()
    assertEquals(Color(0xff654321), secondImage.toPixelMap()[4, 4])
  }

  @Test
  fun nullFrameDoesNotPaintOrRetainAnOldFrame() {
    val frameState = mutableStateOf<EditorDrawFrame?>(frame(background = 0xff123456.toInt()))
    composeRule.setContent {
      EditorRenderSurface(
        frame = frameState.value,
        modifier = fixedSurfaceModifier(),
      )
    }
    composeRule.waitForIdle()
    assertEquals(
      Color(0xff123456),
      composeRule.onRoot().captureToImage().toPixelMap()[4, 4],
    )

    composeRule.runOnIdle { frameState.value = null }
    composeRule.waitForIdle()

    val pixel = composeRule.onRoot().captureToImage().toPixelMap()[4, 4]
    assertEquals(Color.Transparent, pixel)
  }

  @Test
  fun observesPipelinePublicationAndClearsOnSessionDetach() {
    val pipeline = EditorRenderFramePipeline(requestFrame = {})
    val session = pipeline.attach(DocumentId("render-surface-test"))

    composeRule.setContent {
      val frameState = rememberEditorRenderFrameState(pipeline, session)
      EditorRenderSurface(
        frame = frameState.value.frame,
        modifier = fixedSurfaceModifier(),
      )
    }
    composeRule.waitForIdle()
    assertEquals(Color.Transparent, composeRule.onRoot().captureToImage().toPixelMap()[4, 4])

    composeRule.runOnIdle {
      val outcome = pipeline.renderNextFrame(session) { invalidation, _ ->
        frame(background = 0xff234567.toInt(), generation = invalidation.generation)
      }
      assertTrue(outcome?.published == true)
    }
    composeRule.waitForIdle()
    assertEquals(
      Color(0xff234567),
      composeRule.onRoot().captureToImage().toPixelMap()[4, 4],
    )

    composeRule.runOnIdle {
      pipeline.invalidate(session)
      val outcome = pipeline.renderNextFrame(session) { invalidation, _ ->
        frame(background = 0xff765432.toInt(), generation = invalidation.generation)
      }
      assertTrue(outcome?.published == true)
    }
    composeRule.waitForIdle()
    assertEquals(
      Color(0xff765432),
      composeRule.onRoot().captureToImage().toPixelMap()[4, 4],
    )

    composeRule.runOnIdle { assertTrue(pipeline.detach(session)) }
    composeRule.waitForIdle()
    assertEquals(Color.Transparent, composeRule.onRoot().captureToImage().toPixelMap()[4, 4])
  }

  private fun fixedSurfaceModifier(): Modifier =
    Modifier.layout { _, _ ->
      layout(64, 64) {}
    }.testTag("editor-render-surface")

  private fun frame(background: Int, generation: Long = 1L) = EditorDrawFrame(
    documentId = DocumentId("render-surface-test"),
    documentVersion = DocumentVersion(1L),
    visibleRange = TextRange(TextOffset(0L), TextOffset(0L)),
    viewportWidthPx = 64f,
    viewportHeightPx = 64f,
    gutterWidthPx = 0f,
    backgroundArgb = background,
    gutterBackgroundArgb = background,
    lineNumberArgb = 0xffffffff.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 2f,
    gutterMarkerRadiusPx = 2f,
    gutterMarkerGapPx = 1f,
    lines = emptyList(),
    generation = generation,
  )
}
