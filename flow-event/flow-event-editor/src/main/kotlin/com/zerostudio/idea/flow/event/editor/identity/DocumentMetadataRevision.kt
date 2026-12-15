package com.zerostudio.idea.flow.event.editor.identity

/** Monotonic metadata/configuration revision independent from text content revision. */
@JvmInline
public value class DocumentMetadataRevision(public val value: Long) : Comparable<DocumentMetadataRevision> {
  init { require(value >= 0L) }
  override fun compareTo(other: DocumentMetadataRevision): Int = value.compareTo(other.value)
  public fun next(): DocumentMetadataRevision {
    check(value < Long.MAX_VALUE) { "DocumentMetadataRevision overflow" }
    return DocumentMetadataRevision(value + 1L)
  }
  public companion object { public val Initial: DocumentMetadataRevision = DocumentMetadataRevision(0L) }
}
