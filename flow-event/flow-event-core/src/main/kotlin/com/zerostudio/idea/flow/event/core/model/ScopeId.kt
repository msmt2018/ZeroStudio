package com.zerostudio.idea.flow.event.core.model

/** Stable, non-secret identity for one event ownership scope. */
@JvmInline
public value class ScopeId(public val value: String) {
  init {
    requireIdentifier(value, "ScopeId")
  }
}

/** Shared validation for externally supplied opaque identifiers. */
internal fun requireIdentifier(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= 256) { "$name must not exceed 256 characters" }
  require(value.none(Char::isISOControl)) { "$name must not contain control characters" }
}
