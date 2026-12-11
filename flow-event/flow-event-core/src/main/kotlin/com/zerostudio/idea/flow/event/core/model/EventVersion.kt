package com.zerostudio.idea.flow.event.core.model

/** Positive schema version for a typed event contract. */
@JvmInline
public value class EventVersion(public val value: Int) {
  init {
    require(value > 0) { "EventVersion must be positive" }
  }
}
