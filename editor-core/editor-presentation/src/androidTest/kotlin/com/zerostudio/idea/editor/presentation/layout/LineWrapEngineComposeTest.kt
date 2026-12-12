package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.TextOverflow
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LineWrapEngineComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer

  private fun installTextMeasurer() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
    }
    composeRule.waitForIdle()
  }

  @Test
  fun mapsComposeSoftWrapLinesToContiguousAbsoluteUtf16Ranges() {
    installTextMeasurer()
    val text = "The quick brown fox jumps over the lazy dog. ".repeat(8)
    val start = 12_000L

    composeRule.runOnIdle {
      val layout = textMeasurer.measure(
        text = text,
        style = TextStyle(fontSize = 16.sp),
        overflow = TextOverflow.Clip,
        softWrap = true,
        maxLines = Int.MAX_VALUE,
        constraints = Constraints(maxWidth = 180),
      )
      val lines = LineWrapEngine().resolve(text, layout, start)

      assertTrue(lines.size > 1)
      assertEquals(start, lines.first().startUtf16)
      assertEquals(start + text.length, lines.last().endUtf16)
      assertTrue(lines.zipWithNext().all { (left, right) ->
        left.endUtf16 == right.startUtf16 &&
          left.index + 1 == right.index &&
          left.topPx <= right.topPx
      })
      assertTrue(lines.all { it.baselinePx in it.topPx..it.bottomPx })
    }
  }

  @Test
  fun mapsEmptyLogicalLineToOneZeroLengthVisualLine() {
    installTextMeasurer()
    composeRule.runOnIdle {
      val text = ""
      val layout = textMeasurer.measure(
        text = text,
        style = TextStyle(fontSize = 16.sp),
        constraints = Constraints(maxWidth = 180),
      )
      val lines = LineWrapEngine().resolve(text, layout, 99L)

      assertEquals(1, lines.size)
      assertEquals(99L, lines.single().startUtf16)
      assertEquals(99L, lines.single().endUtf16)
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsParagraphSeparatorsBecauseEolTraversalBelongsToDocumentReader() {
    installTextMeasurer()
    composeRule.runOnIdle {
      val text = "first\nsecond"
      val layout = textMeasurer.measure(
        text = text,
        style = TextStyle(fontSize = 16.sp),
        constraints = Constraints(maxWidth = 180),
      )
      LineWrapEngine().resolve(text, layout)
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsComposeResultsMeasuredFromDifferentText() {
    installTextMeasurer()
    composeRule.runOnIdle {
      val layout = textMeasurer.measure(
        text = "original",
        style = TextStyle(fontSize = 16.sp),
        constraints = Constraints(maxWidth = 180),
      )
      LineWrapEngine().resolve("changed", layout)
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsVisualLineCountsAboveTheConfiguredBudget() {
    installTextMeasurer()
    composeRule.runOnIdle {
      val text = "wrap ".repeat(100)
      val layout = textMeasurer.measure(
        text = text,
        style = TextStyle(fontSize = 16.sp),
        constraints = Constraints(maxWidth = 20),
      )
      LineWrapEngine(maxVisualLines = 1).resolve(text, layout)
    }
  }
}
