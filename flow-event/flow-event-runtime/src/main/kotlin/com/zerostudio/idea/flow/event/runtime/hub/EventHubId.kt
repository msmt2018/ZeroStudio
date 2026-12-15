package com.zerostudio.idea.flow.event.runtime.hub

/** Stable identity for one explicitly owned runtime hub. */
@JvmInline
public value class EventHubId(public val value: String) {
  init {
    require(value.isNotBlank()) { "Hub id must not be blank" }
    require(value == value.trim()) { "Hub id must not have leading or trailing whitespace" }
  }
}
