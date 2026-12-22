package com.zerostudio.idea.editor.language.platform.codeInsight.multiverse

/** Stable identity for an independent semantic/PSI view of a document. */
@JvmInline
value class CodeInsightContext(val id: String) {
  init { require(id.isNotBlank()) { "Context id must not be blank" } }
  companion object { @JvmField val DEFAULT = CodeInsightContext("default") }
}
