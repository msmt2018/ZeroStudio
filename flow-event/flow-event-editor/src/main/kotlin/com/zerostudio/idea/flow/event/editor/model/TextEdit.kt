package com.zerostudio.idea.flow.event.editor.model
/** Half-open range in UTF-16 code units, matching Kotlin/JVM String indexing. */
public data class TextRange(public val start: Int, public val endExclusive: Int) {
 init { require(start >= 0); require(endExclusive >= start) }
 public val length: Int get() = endExclusive - start
 public val isEmpty: Boolean get() = start == endExclusive
 public fun contains(offset: Int): Boolean = offset >= start && offset < endExclusive
 public fun intersects(other: TextRange): Boolean = start < other.endExclusive && other.start < endExclusive
 public fun shift(delta: Int): TextRange {
  val s = Math.addExact(start, delta); val e = Math.addExact(endExclusive, delta)
  require(s >= 0); return TextRange(s, e)
 }
}
public data class TextEdit(public val range: TextRange, public val replacement: String) {
 public val insertedLength: Int get() = replacement.length
 public val lengthDelta: Long get() = replacement.length.toLong() - range.length.toLong()
}