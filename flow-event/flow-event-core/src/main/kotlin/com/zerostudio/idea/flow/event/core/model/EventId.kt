package com.zerostudio.idea.flow.event.core.model

import java.util.UUID

/**
 * Stable identifier for one event occurrence.
 *
 * The value is intentionally opaque: callers may supply externally meaningful identifiers, while
 * [random] provides collision-resistant identifiers for events created inside this process.
 */
@JvmInline
public value class EventId(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventId must not be blank" }
  }

  public companion object {
    /** Creates a UUID-backed identifier suitable for an event that has no external identity. */
    public fun random(): EventId = EventId(UUID.randomUUID().toString())
  }
}
