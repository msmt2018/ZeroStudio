package com.zerostudio.idea.flow.event.core.model

/** Stable identifier for the module, process, or external system producing an event. */
@JvmInline
public value class EventOrigin(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventOrigin must not be blank" }
  }
}
