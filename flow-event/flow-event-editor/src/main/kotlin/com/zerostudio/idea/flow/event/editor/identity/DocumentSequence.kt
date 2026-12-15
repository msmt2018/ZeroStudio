package com.zerostudio.idea.flow.event.editor.identity

/** Ordered position within one document stream generation; not a Core EventSequence. */
@JvmInline
public value class DocumentSequence(public val value: Long) : Comparable<DocumentSequence> {
  init {
    require(value >= 0L) { "DocumentSequence must be non-negative" }
  }

  override fun compareTo(other: DocumentSequence): Int = value.compareTo(other.value)

  public fun next(): DocumentSequence {
    check(value < Long.MAX_VALUE) { "DocumentSequence overflow" }
    return DocumentSequence(value + 1L)
  }

  public companion object {
    public val Initial: DocumentSequence = DocumentSequence(0L)
    public val First: DocumentSequence = DocumentSequence(1L)
  }
}
