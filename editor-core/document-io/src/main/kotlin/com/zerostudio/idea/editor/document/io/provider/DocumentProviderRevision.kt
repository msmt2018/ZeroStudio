package com.zerostudio.idea.editor.document.io.provider

@JvmInline
value class DocumentProviderRevision(val value: String) {
  init { require(value.isNotBlank()) }
  fun matches(other: DocumentProviderRevision?): Boolean = other != null && value == other.value
}