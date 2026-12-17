package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.runtime.internal.requireRuntimeIdentifier

/** Stable identity for one explicitly owned runtime hub. */
@JvmInline
public value class EventHubId(public val value: String) {
  init {
    requireRuntimeIdentifier(value, "Hub id")
    require(value == value.trim()) { "Hub id must not have leading or trailing whitespace" }
  }
}
