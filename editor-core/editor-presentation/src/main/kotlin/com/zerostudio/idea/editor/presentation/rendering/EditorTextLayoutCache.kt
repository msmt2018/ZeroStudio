package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import kotlin.math.ceil

/**
 * Bounded, renderer-local cache of Compose text measurements.
 *
 * The cache key includes the TextMeasurer identity, text, complete TextStyle and
 * width constraint. A result therefore cannot be reused across font resolvers,
 * density-derived styles, colors, or line-width changes. Entries retain only
 * visible-run strings and are bounded by both entry count and UTF-16 payload.
 */
class EditorTextLayoutCache(
  private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
  private val maxTextUnits: Int = DEFAULT_MAX_TEXT_UNITS,
) {
  private val entries = LinkedHashMap<LayoutKey, CacheEntry>(16, 0.75f, true)
  private var retainedTextUnits = 0
  private var hits = 0L
  private var misses = 0L
  private var evictions = 0L

  init {
    require(maxEntries > 0)
    require(maxTextUnits > 0)
  }

  fun measure(
    textMeasurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidthPx: Float,
  ): TextLayoutResult {
    require(maxWidthPx.isFinite() && maxWidthPx > 0f)
    val width = ceil(maxWidthPx).toInt().coerceAtLeast(1)
    val key = LayoutKey(textMeasurer, text, style, width)
    synchronized(this) {
      entries[key]?.let {
        hits++
        return it.result
      }
      misses++
    }

    val measured = textMeasurer.measure(
      text = AnnotatedString(text),
      style = style,
      overflow = TextOverflow.Clip,
      softWrap = false,
      maxLines = 1,
      constraints = Constraints(maxWidth = width),
    )

    synchronized(this) {
      // A concurrent draw may have populated the same key while measurement ran.
      entries[key]?.let { return it.result }
      val weight = text.length
      if (weight <= maxTextUnits) {
        entries[key] = CacheEntry(measured, weight)
        retainedTextUnits += weight
        trimToBudget()
      }
    }
    return measured
  }

  /** Drop cached paragraph layouts after font, theme, density or renderer reconfiguration. */
  @Synchronized
  fun clear() {
    entries.clear()
    retainedTextUnits = 0
  }

  @Synchronized
  fun statistics(): EditorTextLayoutCacheStatistics =
    EditorTextLayoutCacheStatistics(
      entries = entries.size,
      retainedTextUnits = retainedTextUnits,
      hits = hits,
      misses = misses,
      evictions = evictions,
    )

  private fun trimToBudget() {
    val iterator = entries.entries.iterator()
    while ((entries.size > maxEntries || retainedTextUnits > maxTextUnits) && iterator.hasNext()) {
      val eldest = iterator.next()
      retainedTextUnits -= eldest.value.textUnits
      iterator.remove()
      evictions++
    }
  }

  private data class CacheEntry(
    val result: TextLayoutResult,
    val textUnits: Int,
  )

  private class LayoutKey(
    private val measurer: TextMeasurer,
    private val text: String,
    private val style: TextStyle,
    private val width: Int,
  ) {
    override fun equals(other: Any?): Boolean =
      other is LayoutKey &&
        measurer === other.measurer &&
        text == other.text &&
        style == other.style &&
        width == other.width

    override fun hashCode(): Int {
      var result = System.identityHashCode(measurer)
      result = 31 * result + text.hashCode()
      result = 31 * result + style.hashCode()
      result = 31 * result + width
      return result
    }
  }

  companion object {
    const val DEFAULT_MAX_ENTRIES = 2_048
    const val DEFAULT_MAX_TEXT_UNITS = 512 * 1024
  }
}

data class EditorTextLayoutCacheStatistics(
  val entries: Int,
  val retainedTextUnits: Int,
  val hits: Long,
  val misses: Long,
  val evictions: Long,
)
