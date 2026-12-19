package com.zerostudio.idea.flow.event.contracts.common

internal const val MAX_STABLE_ID_LENGTH: Int = 256

/** Validates opaque stable identifiers without normalizing caller input. */
internal fun requireStableId(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= MAX_STABLE_ID_LENGTH) { "$name must be at most $MAX_STABLE_ID_LENGTH characters" }
  require(value.none { Character.isISOControl(it) }) { "$name must not contain ISO control characters" }
}

/** Validates bounded lexical labels that are not identities. */
internal fun requireBoundedLabel(value: String, name: String, maxLength: Int) {
  require(maxLength > 0) { "maxLength must be positive" }
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= maxLength) { "$name must be at most $maxLength characters" }
  require(value.none { Character.isISOControl(it) }) { "$name must not contain ISO control characters" }
}
