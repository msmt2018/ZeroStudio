package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class EditorTextLayoutCacheComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer

  private fun installComposeTextMeasurer() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
      LocalDensity.current
      LocalLayoutDirection.current
    }
    composeRule.waitForIdle()
  }

  @Test
  fun reusesTheExactComposeParagraphForAnIdenticalVisibleRunKey() {
    installComposeTextMeasurer()
    val cache = EditorTextLayoutCache()
    val style = TextStyle(fontSize = 16.sp)

    composeRule.runOnIdle {
      val first = cache.measure(textMeasurer, "office العربية", style, 320f)
      val second = cache.measure(textMeasurer, "office العربية", style, 320f)

      assertSame(first, second)
      assertEquals(1, cache.statistics().entries)
      assertEquals(1L, cache.statistics().misses)
      assertEquals(1L, cache.statistics().hits)
    }
  }

  @Test
  fun isolatesParagraphsByCompleteTextStyleAndWidthConstraint() {
    installComposeTextMeasurer()
    val cache = EditorTextLayoutCache(maxEntries = 4, maxTextUnits = 256)
    val baseStyle = TextStyle(fontSize = 16.sp)

    composeRule.runOnIdle {
      val base = cache.measure(textMeasurer, "Latin العربية", baseStyle, 320f)
      val changedStyle = cache.measure(
        textMeasurer,
        "Latin العربية",
        baseStyle.copy(fontSize = 18.sp),
        320f,
      )
      val changedWidth = cache.measure(textMeasurer, "Latin العربية", baseStyle, 321f)

      assertNotSame(base, changedStyle)
      assertNotSame(base, changedWidth)
      assertEquals(3, cache.statistics().entries)
      assertEquals(3L, cache.statistics().misses)
    }
  }

  @Test
  fun boundsRetainedVisibleTextAndDoesNotCacheAnOversizedRun() {
    installComposeTextMeasurer()
    val cache = EditorTextLayoutCache(maxEntries = 1, maxTextUnits = 8)
    val style = TextStyle(fontSize = 14.sp)

    composeRule.runOnIdle {
      cache.measure(textMeasurer, "0123456789", style, 240f)
      assertEquals(0, cache.statistics().entries)
      assertEquals(0, cache.statistics().retainedTextUnits)

      cache.measure(textMeasurer, "abc", style, 240f)
      cache.measure(textMeasurer, "defg", style, 240f)

      val statistics = cache.statistics()
      assertEquals(1, statistics.entries)
      assertEquals(4, statistics.retainedTextUnits)
      assertEquals(1L, statistics.evictions)
      assertEquals(3L, statistics.misses)
    }
  }

  @Test
  fun clearingDropsParagraphReferencesWithoutResettingLifetimeCounters() {
    installComposeTextMeasurer()
    val cache = EditorTextLayoutCache()
    val style = TextStyle(fontSize = 15.sp)

    composeRule.runOnIdle {
      cache.measure(textMeasurer, "visible window", style, 240f)
      cache.measure(textMeasurer, "visible window", style, 240f)
      cache.clear()

      val statistics = cache.statistics()
      assertEquals(0, statistics.entries)
      assertEquals(0, statistics.retainedTextUnits)
      assertEquals(1L, statistics.hits)
      assertEquals(1L, statistics.misses)
    }
  }
}
