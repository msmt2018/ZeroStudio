package com.zerostudio.idea.editor.api.model

/**
 * Column unit used by protocol and platform coordinate systems.
 *
 * The editor's canonical global offset is always a UTF-8 byte offset, regardless of the source
 * file's on-disk charset. Line/column coordinates are never implicitly interchangeable.
 */
enum class TextCoordinateEncoding {
  /** Number of UTF-8 bytes from the start of the logical line. */
  UTF8,
  /** Number of UTF-16 code units from the start of the logical line. */
  UTF16,
  /** Number of Unicode scalar values from the start of the logical line. */
  UTF32,
}

/** A zero-based logical line and a column measured in [encoding] units. */
data class TextCoordinate(
  val line: Long,
  val column: Long,
  val encoding: TextCoordinateEncoding,
) {
  init {
    require(line >= 0L) { "Line must be non-negative" }
    require(column >= 0L) { "Column must be non-negative" }
  }
}
