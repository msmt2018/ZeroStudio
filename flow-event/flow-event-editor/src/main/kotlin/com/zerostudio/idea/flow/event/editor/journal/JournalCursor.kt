package com.zerostudio.idea.flow.event.editor.journal

/** Cursor in one document journal; distinct from document and Core event sequences. */
@JvmInline
public value class JournalCursor(public val value: Long) : Comparable<JournalCursor> {
  init { require(value >= 0L) { "JournalCursor must be non-negative" } }
  override fun compareTo(other: JournalCursor): Int = value.compareTo(other.value)
  public fun next(): JournalCursor {
    check(value < Long.MAX_VALUE) { "JournalCursor overflow" }
    return JournalCursor(value + 1L)
  }
  public companion object { public val Initial: JournalCursor = JournalCursor(0L) }
}
