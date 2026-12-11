package com.zerostudio.idea.editor.api.model

/**
 * Converts line-local UTF-8 byte offsets and protocol columns without allocating encoded copies
 * for each prefix. All accepted coordinates land on Unicode scalar boundaries.
 *
 * The caller is responsible for resolving the logical line and excluding its line terminator.
 * This adapter is intentionally stateless so snapshot implementations can use it with bounded
 * decoded line windows. It validates the UTF-16 prefix needed to reach the requested coordinate;
 * it does not scan the unneeded suffix of a potentially very long line.
 *
 * This adapter uses Int-indexed CharSequence windows. It is not a global document offset mapper;
 * global UTF-8 offsets and logical line lookup remain the responsibility of DocumentSnapshot.
 */
object TextCoordinateAdapter {

  fun toUtf8ByteOffset(line: CharSequence, coordinate: TextCoordinate): Int {
    require(coordinate.line >= 0L)
    require(coordinate.column <= Int.MAX_VALUE.toLong()) { "Column exceeds supported line range" }
    val target = coordinate.column.toInt()
    var units = 0
    var bytes = 0
    var index = 0
    while (index < line.length) {
      if (units == target) return bytes
      val first = line[index]
      val codePoint: Int
      val charCount: Int
      when {
        first.isHighSurrogate() -> {
          require(index + 1 < line.length && line[index + 1].isLowSurrogate()) {
            "Malformed UTF-16: unpaired high surrogate"
          }
          codePoint = Character.toCodePoint(first, line[index + 1])
          charCount = 2
        }
        first.isLowSurrogate() -> throw IllegalArgumentException("Malformed UTF-16: unpaired low surrogate")
        else -> {
          codePoint = first.code
          charCount = 1
        }
      }
      val unitWidth = when (coordinate.encoding) {
        TextCoordinateEncoding.UTF8 -> utf8Width(codePoint)
        TextCoordinateEncoding.UTF16 -> charCount
        TextCoordinateEncoding.UTF32 -> 1
      }
      if (target < units + unitWidth) {
        throw IllegalArgumentException("Column splits a Unicode scalar value")
      }
      units += unitWidth
      bytes += utf8Width(codePoint)
      index += charCount
    }
    require(units == target) { "Column is outside the logical line" }
    return bytes
  }

  fun fromUtf8ByteOffset(line: CharSequence, byteOffset: Int, encoding: TextCoordinateEncoding): TextCoordinate {
    require(byteOffset >= 0)
    var units = 0L
    var bytes = 0
    var index = 0
    while (index < line.length) {
      if (bytes == byteOffset) return TextCoordinate(0L, units, encoding)
      val first = line[index]
      val codePoint: Int
      val charCount: Int
      when {
        first.isHighSurrogate() -> {
          require(index + 1 < line.length && line[index + 1].isLowSurrogate()) {
            "Malformed UTF-16: unpaired high surrogate"
          }
          codePoint = Character.toCodePoint(first, line[index + 1])
          charCount = 2
        }
        first.isLowSurrogate() -> throw IllegalArgumentException("Malformed UTF-16: unpaired low surrogate")
        else -> {
          codePoint = first.code
          charCount = 1
        }
      }
      val width = utf8Width(codePoint)
      require(byteOffset >= bytes + width || byteOffset == bytes) {
        "Byte offset splits a UTF-8 encoded Unicode scalar"
      }
      bytes += width
      units += when (encoding) {
        TextCoordinateEncoding.UTF8 -> width.toLong()
        TextCoordinateEncoding.UTF16 -> charCount.toLong()
        TextCoordinateEncoding.UTF32 -> 1L
      }
      index += charCount
    }
    require(bytes == byteOffset) { "Byte offset is outside the logical line" }
    return TextCoordinate(0L, units, encoding)
  }

  private fun utf8Width(codePoint: Int): Int = when {
    codePoint <= 0x7F -> 1
    codePoint <= 0x7FF -> 2
    codePoint <= 0xFFFF -> 3
    else -> 4
  }
}
