package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class FontMetricsCacheComposeTest {
  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var textMeasurer: TextMeasurer
  private lateinit var density: Density
  private lateinit var layoutDirection: LayoutDirection

  private fun installComposeMeasurementEnvironment() {
    composeRule.setContent {
      textMeasurer = rememberTextMeasurer()
      density = LocalDensity.current
      layoutDirection = LocalLayoutDirection.current
    }
    composeRule.waitForIdle()
  }

  @Test
  fun measuresAndReusesLineMetricsFromTheRealComposeParagraphBackend() {
    installComposeMeasurementEnvironment()
    val cache = FontMetricsCache()
    val style = TextStyle(fontSize = 16.sp)

    composeRule.runOnIdle {
      val first = cache.measure(textMeasurer, style, density, layoutDirection)
      val second = cache.measure(textMeasurer, style, density, layoutDirection)

      assertEquals(first, second)
      assertEquals(1, cache.statistics().entries)
      assertEquals(1L, cache.statistics().misses)
      assertEquals(1L, cache.statistics().hits)
      assertEquals(first.lineHeightPx, first.ascentPx + first.descentPx, 0.5f)
      assertEquals(first.firstBaselinePx, first.ascentPx, 0f)
    }
  }

  @Test
  fun densityAndLayoutDirectionAreIndependentCacheDimensions() {
    installComposeMeasurementEnvironment()
    val cache = FontMetricsCache(maxEntries = 2)
    val style = TextStyle(fontSize = 16.sp)

    composeRule.runOnIdle {
      val baseline = cache.measure(textMeasurer, style, density, layoutDirection)
      val highDensity = Density(density.density * 1.5f, density.fontScale)
      val scaled = cache.measure(textMeasurer, style, highDensity, layoutDirection)
      val oppositeDirection = if (layoutDirection == LayoutDirection.Ltr) {
        LayoutDirection.Rtl
      } else {
        LayoutDirection.Ltr
      }
      cache.measure(textMeasurer, style, density, oppositeDirection)

      assertTrue(kotlin.math.abs(baseline.lineHeightPx - scaled.lineHeightPx) > 0.5f)
      assertEquals(2, cache.statistics().entries)
      assertEquals(1L, cache.statistics().evictions)
      assertEquals(3L, cache.statistics().misses)
    }
  }

  @Test
  fun clearReleasesMeasuredMetricsAndPreservesLifetimeStatistics() {
    installComposeMeasurementEnvironment()
    val cache = FontMetricsCache()
    val style = TextStyle(fontSize = 14.sp)

    composeRule.runOnIdle {
      cache.measure(textMeasurer, style, density, layoutDirection)
      cache.measure(textMeasurer, style, density, layoutDirection)
      cache.clear()

      val statistics = cache.statistics()
      assertEquals(0, statistics.entries)
      assertEquals(1L, statistics.misses)
      assertEquals(1L, statistics.hits)
      assertEquals(0L, statistics.evictions)
    }
  }
}
