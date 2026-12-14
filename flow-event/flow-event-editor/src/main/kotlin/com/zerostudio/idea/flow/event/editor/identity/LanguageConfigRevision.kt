package com.zerostudio.idea.flow.event.editor.identity

/** Revision of language/parser configuration independently from document content. */
@JvmInline
public value class LanguageConfigRevision(public val value: Long) : Comparable<LanguageConfigRevision> {
  init { require(value >= 0L) { "LanguageConfigRevision must be non-negative" } }
  override fun compareTo(other: LanguageConfigRevision): Int = value.compareTo(other.value)
  public fun next(): LanguageConfigRevision {
    check(value < Long.MAX_VALUE) { "LanguageConfigRevision overflow" }
    return LanguageConfigRevision(value + 1L)
  }
  public companion object { public val Initial: LanguageConfigRevision = LanguageConfigRevision(0L) }
}
