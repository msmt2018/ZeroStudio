package com.zerostudio.idea.flow.event.editor.model
@JvmInline public value class DocumentRevision(public val value: Long) : Comparable<DocumentRevision> {
 init { require(value >= 0L) }
 override fun compareTo(other: DocumentRevision): Int = value.compareTo(other.value)
 public fun next(): DocumentRevision { check(value < Long.MAX_VALUE); return DocumentRevision(value + 1L) }
 public companion object { public val Initial = DocumentRevision(0L) }
}
@JvmInline public value class DocumentSequence(public val value: Long) : Comparable<DocumentSequence> {
 init { require(value >= 0L) }
 override fun compareTo(other: DocumentSequence): Int = value.compareTo(other.value)
 public fun next(): DocumentSequence { check(value < Long.MAX_VALUE); return DocumentSequence(value + 1L) }
 public companion object { public val Initial = DocumentSequence(0L) }
}