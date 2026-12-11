package com.zerostudio.idea.editorcore.compose

/**
 * Immutable line index for one already-bounded editor window.
 *
 * Offsets are UTF-16 indices because Compose text input exposes UTF-16 selection offsets.
 * The authoritative document continues to use UTF-8 byte offsets; callers must translate through
 * the active document snapshot before applying edits. CRLF is treated as one line terminator.
 *
 * This index never reads the backing document and must only be built from the current bounded
 * window (ComposeEditorState caps that window at 512 KiB).
 */
class EditorLineIndex private constructor(
  private val starts: IntArray,
  private val contentEnds: IntArray,
  val textLength: Int,
  val firstDocumentLine: Long,
) {
  val lineCount: Int get() = starts.size

  fun lineStart(line: Int): Int {
    require(line in 0 until lineCount) { "Line $line is outside 0 until $lineCount" }
    return starts[line]
  }

  fun lineContentEnd(line: Int): Int {
    require(line in 0 until lineCount) { "Line $line is outside 0 until $lineCount" }
    return contentEnds[line]
  }

  fun lineLength(line: Int): Int = lineContentEnd(line) - lineStart(line)

  /** Maps a UTF-16 offset to a zero-based local logical line. */
  fun lineAt(offset: Int): Int {
    require(offset in 0..textLength) { "Offset $offset is outside 0..$textLength" }
    var low = 0
    var high = starts.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      if (starts[middle] <= offset) low = middle + 1 else high = middle - 1
    }
    return high.coerceAtLeast(0)
  }

  fun documentLineAt(offset: Int): Long {
    val localLine = lineAt(offset).toLong()
    check(firstDocumentLine <= Long.MAX_VALUE - localLine) { "Document line number overflow" }
    return firstDocumentLine + localLine
  }

  /**
   * Returns a clamped inclusive line range for viewport virtualization.
   * [overscan] adds rows on both sides to avoid visible pop-in during scrolling.
   */
  fun visibleLines(
    firstVisibleLine: Int,
    visibleLineCount: Int,
    overscan: Int = DEFAULT_OVERSCAN_LINES,
  ): IntRange {
    require(visibleLineCount > 0) { "visibleLineCount must be positive" }
    require(overscan >= 0) { "overscan cannot be negative" }
    val first = firstVisibleLine.coerceIn(0, lineCount - 1)
    val lastVisible = (first.toLong() + visibleLineCount - 1L)
      .coerceAtMost((lineCount - 1).toLong()).toInt()
    return (first - overscan).coerceAtLeast(0)..(lastVisible + overscan).coerceAtMost(lineCount - 1)
  }

  companion object {
    const val DEFAULT_OVERSCAN_LINES = 2

    /**
     * Builds an index in O(window UTF-16 length) time and O(line count) memory.
     * Primitive builders avoid boxing each line offset; input must be a bounded window.
     */
    fun build(text: String, firstDocumentLine: Long = 0L): EditorLineIndex {
      require(firstDocumentLine >= 0L) { "firstDocumentLine cannot be negative" }
      val starts = IntArrayBuilder()
      val ends = IntArrayBuilder()
      starts.add(0)

      var index = 0
      while (index < text.length) {
        when (text[index]) {
          '\r' -> {
            ends.add(index)
            index += if (index + 1 < text.length && text[index + 1] == '\n') 2 else 1
            starts.add(index)
          }
          '\n' -> {
            ends.add(index)
            index++
            starts.add(index)
          }
          else -> index++
        }
      }
      ends.add(text.length)

      return EditorLineIndex(
        starts = starts.toArray(),
        contentEnds = ends.toArray(),
        textLength = text.length,
        firstDocumentLine = firstDocumentLine,
      )
    }
  }
}

private class IntArrayBuilder(initialCapacity: Int = 16) {
  private var values = IntArray(initialCapacity)
  private var size = 0

  fun add(value: Int) {
    if (size == values.size) values = values.copyOf(values.size * 2)
    values[size++] = value
  }

  fun toArray(): IntArray = values.copyOf(size)
}
