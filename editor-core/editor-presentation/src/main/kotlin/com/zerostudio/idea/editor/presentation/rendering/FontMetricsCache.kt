package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.max

/**
 * Renderer-local cache of measured font line-box metrics.
 *
 * Metrics are measured from a representative glyph sequence using the same
 * Compose paragraph backend as visible text. They describe the resulting
 * Compose line box (baseline, ascent-like and descent-like extents), not raw
 * OpenType/TrueType font-table values. The key isolates font resolver,
 * complete style, density and layout direction.
 *
 * This cache is deliberately independent from [EditorTextLayoutCache]:
 * callers that only need baseline/line-height information do not need to
 * retain a complete visible-run TextLayoutResult.
 */
class FontMetricsCache(
  private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) {
  private val entries = LinkedHashMap<MetricsKey, EditorFontMetrics>(16, 0.75f, true)
  private var hits = 0L
  private var misses = 0L
  private var evictions = 0L

  init {
    require(maxEntries > 0) { "Font metrics cache capacity must be positive" }
  }

  fun measure(
    textMeasurer: TextMeasurer,
    style: TextStyle,
    density: Density,
    layoutDirection: LayoutDirection,
  ): EditorFontMetrics {
    val key = MetricsKey(textMeasurer, style, density.density, density.fontScale, layoutDirection)
    synchronized(this) {
      entries[key]?.let {
        hits++
        return it
      }
      misses++
    }

    val layout = textMeasurer.measure(
      text = METRICS_SAMPLE,
      style = style,
      overflow = TextOverflow.Clip,
      softWrap = false,
      maxLines = 1,
      constraints = Constraints(),
      layoutDirection = layoutDirection,
      density = density,
    )
    val height = layout.size.height.toFloat()
    val firstBaseline = layout.firstBaseline
    val lastBaseline = layout.lastBaseline
    require(height.isFinite() && height > 0f)
    require(firstBaseline.isFinite() && lastBaseline.isFinite())
    require(firstBaseline >= 0f && firstBaseline <= height)
    require(lastBaseline >= firstBaseline && lastBaseline <= height)

    val measured = EditorFontMetrics(
      lineHeightPx = height,
      firstBaselinePx = firstBaseline,
      lastBaselinePx = lastBaseline,
      ascentPx = firstBaseline,
      descentPx = height - firstBaseline,
    )

    synchronized(this) {
      entries[key]?.let { return it }
      entries[key] = measured
      trimToBudget()
    }
    return measured
  }

  @Synchronized
  fun clear() {
    entries.clear()
  }

  @Synchronized
  fun statistics(): FontMetricsCacheStatistics =
    FontMetricsCacheStatistics(
      entries = entries.size,
      hits = hits,
      misses = misses,
      evictions = evictions,
    )

  private fun trimToBudget() {
    val iterator = entries.entries.iterator()
    while (entries.size > maxEntries && iterator.hasNext()) {
      iterator.next()
      iterator.remove()
      evictions++
    }
  }

  private class MetricsKey(
    private val measurer: TextMeasurer,
    private val style: TextStyle,
    private val density: Float,
    private val fontScale: Float,
    private val layoutDirection: LayoutDirection,
  ) {
    override fun equals(other: Any?): Boolean =
      other is MetricsKey &&
        measurer === other.measurer &&
        style == other.style &&
        density == other.density &&
        fontScale == other.fontScale &&
        layoutDirection == other.layoutDirection

    override fun hashCode(): Int {
      var result = System.identityHashCode(measurer)
      result = 31 * result + style.hashCode()
      result = 31 * result + density.hashCode()
      result = 31 * result + fontScale.hashCode()
      result = 31 * result + layoutDirection.hashCode()
      return result
    }
  }

  companion object {
    const val DEFAULT_MAX_ENTRIES = 256
    private val METRICS_SAMPLE = AnnotatedString("HgÅÉgjpq")
  }
}

/**
 * Metrics of the Compose-measured one-line sample.
 *
 * [ascentPx] and [descentPx] are line-box extents relative to the first
 * baseline; they are suitable for renderer baseline alignment, not glyph
 * ink-bound calculations.
 */
data class EditorFontMetrics(
  val lineHeightPx: Float,
  val firstBaselinePx: Float,
  val lastBaselinePx: Float,
  val ascentPx: Float,
  val descentPx: Float,
) {
  init {
    require(lineHeightPx.isFinite() && lineHeightPx > 0f)
    require(firstBaselinePx.isFinite() && firstBaselinePx in 0f..lineHeightPx)
    require(lastBaselinePx.isFinite() && lastBaselinePx in firstBaselinePx..lineHeightPx)
    require(ascentPx.isFinite() && ascentPx >= 0f)
    require(descentPx.isFinite() && descentPx >= 0f)
    require(max(ascentPx + descentPx, 0f) <= lineHeightPx + 0.5f)
  }
}

data class FontMetricsCacheStatistics(
  val entries: Int,
  val hits: Long,
  val misses: Long,
  val evictions: Long,
)
