package com.zerostudio.idea.flow.event.runtime.internal

/** Validates opaque Runtime-owned identifiers without normalizing or changing their identity. */
internal fun requireRuntimeIdentifier(value: String, name: String) {
  require(value.isNotBlank()) { "$name must not be blank" }
  require(value.length <= 256) { "$name must be at most 256 characters" }
  require(value.none(Character::isISOControl)) {
    "$name must not contain control characters"
  }
}
