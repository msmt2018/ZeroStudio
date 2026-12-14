package com.zerostudio.idea.flow.event.editor.model

/**
 * Half-open canonical UTF-8 byte range [start,end) in a named document revision.
 *
 * This is a protocol value, not an editor-api replacement. The adapter maps editor-api TextRange
 * byte offsets losslessly and supplies the base revision in the containing transaction.
 */
public data class TextByteRange(
  public val start: Long,
  public val endExclusive: Long,
) {
  init {
    require(start >= 0L) { "Range start must be non-negative" }
    require(endExclusive >= start) { "Range end must not precede start" }
  }

  public val length: Long
    get() = endExclusive - start

  public val isEmpty: Boolean
    get() = start == endExclusive
}
