package com.zerostudio.idea.flow.event.editor.identity

/** Stable identity of one atomic document transaction. */
@JvmInline
public value class TransactionId(public val value: String) {
  init {
    require(value.isNotBlank()) { "TransactionId must not be blank" }
    require(value.length <= 256) { "TransactionId must be at most 256 characters" }
  }
}
