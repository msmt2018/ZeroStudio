package com.zerostudio.idea.flow.event.editor.identity

/** Stable identity for one active consumer registration on a document delta stream. */
@JvmInline
public value class DocumentConsumerId(public val value: String) {
  init {
    require(value.isNotBlank()) { "DocumentConsumerId must not be blank" }
    require(value.length <= 256) { "DocumentConsumerId must be at most 256 characters" }
  }
}
