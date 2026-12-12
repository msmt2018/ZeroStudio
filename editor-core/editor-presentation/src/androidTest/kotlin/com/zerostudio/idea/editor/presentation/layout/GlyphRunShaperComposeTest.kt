package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class GlyphRunShaperComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer

  private fun installComposeTextMeasurer() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun shapesMixedDirectionTextAsOneParagraphAndReturnsAbsoluteRunRanges() {
    installComposeTextMeasurer()
    val shaper = GlyphRunShaper()
    val text = "editor العربية 123"

    composeRule.runOnIdle {
      val shaped = shaper.shape(
        textMeasurer = textMeasurer,
        text = text,
        style = TextStyle(fontSize = 18.sp),
        maxWidthPx = 640f,
        windowStartUtf16 = 40_000L,
      )

      assertEquals(text, shaped.layoutResult.layoutInput.text.text)
      assertEquals(1, shaped.layoutResult.lineCount)
      assertEquals(40_000L, shaped.windowStartUtf16)
      assertEquals(40_000L + text.length, shaped.windowEndUtf16)
      assertTrue(shaped.bidi.logicalRuns.size >= 2)
      assertTrue(shaped.bidi.logicalRuns.any { it.direction == BidiRunDirection.LTR })
      assertTrue(shaped.bidi.logicalRuns.any { it.direction == BidiRunDirection.RTL })
      assertEquals(40_000L, shaped.bidi.logicalRuns.first().startUtf16)
      assertEquals(shaped.windowEndUtf16, shaped.bidi.logicalRuns.last().endUtf16)
      assertTrue(shaped.bidi.visualRuns.zipWithNext().all { (left, right) ->
        left.leftPx <= right.leftPx
      })
    }
  }

  @Test
  fun cacheReusesTheWholeShapedParagraphRatherThanDirectionalFragments() {
    installComposeTextMeasurer()
    val shaper = GlyphRunShaper()
    val text = "office אבג"

    composeRule.runOnIdle {
      val first = shaper.shape(textMeasurer, text, TextStyle(fontSize = 16.sp), 400f)
      val second = shaper.shape(textMeasurer, text, TextStyle(fontSize = 16.sp), 400f)

      assertTrue(first.layoutResult === second.layoutResult)
      assertEquals(1, shaper.cacheStatistics().entries)
      assertEquals(1L, shaper.cacheStatistics().hits)
      assertEquals(1L, shaper.cacheStatistics().misses)
      assertFalse(first.bidi.logicalRuns.isEmpty())
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsParagraphSeparatorsInsteadOfSilentlyShapingMultipleLines() {
    installComposeTextMeasurer()
    composeRule.runOnIdle {
      GlyphRunShaper().shape(
        textMeasurer,
        "first\nsecond",
        TextStyle(fontSize = 16.sp),
        400f,
      )
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsWindowsThatSplitASurrogatePairBeforeComposeMeasurement() {
    installComposeTextMeasurer()
    composeRule.runOnIdle {
      GlyphRunShaper().shape(
        textMeasurer,
        "\uD83D",
        TextStyle(fontSize = 16.sp),
        400f,
      )
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsOversizedSegmentsBeforeComposeMeasurement() {
    installComposeTextMeasurer()
    composeRule.runOnIdle {
      GlyphRunShaper(maxTextUnits = 4).shape(
        textMeasurer,
        "12345",
        TextStyle(fontSize = 16.sp),
        400f,
      )
    }
  }
}
