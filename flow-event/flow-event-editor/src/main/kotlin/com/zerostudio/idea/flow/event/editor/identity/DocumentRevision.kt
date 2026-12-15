package com.zerostudio.idea.flow.event.editor.identity

/** Monotonic revision of committed document content; independent from event delivery sequence. */
@JvmInline
public value class DocumentRevision(public val value: Long) : Comparable<DocumentRevision> {
  init {
    require(value >= 0L) { "DocumentRevision must be non-negative" }
  }

  override fun compareTo(other: DocumentRevision): Int = value.compareTo(other.value)

  public fun next(): DocumentRevision {
    check(value < Long.MAX_VALUE) { "DocumentRevision overflow" }
    return DocumentRevision(value + 1L)
  }

  public companion object {
    public val Initial: DocumentRevision = DocumentRevision(0L)
  }
}
