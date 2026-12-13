package com.zerostudio.idea.flow.event.core.model

import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

/**
 * Stable identifier for one event occurrence.
 *
 * The value is intentionally opaque: callers may supply externally meaningful identifiers, while
 * [random] provides collision-resistant identifiers for events created inside this process.
 * Event IDs are correlation identifiers, not secrets or authentication tokens.
 */
@JvmInline
public value class EventId(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventId must not be blank" }
  }

  public companion object {
    /**
     * Creates a UUID v4 without SecureRandom initialization on the event-publication hot path.
     *
     * ThreadLocalRandom avoids shared-generator contention. The version and RFC 4122 variant bits
     * are explicitly set so the resulting identifier retains the standard UUID v4 representation.
     */
    public fun random(): EventId {
      val random = ThreadLocalRandom.current()
      val mostSignificantBits = (random.nextLong() and -0xF001L) or 0x4000L
      val leastSignificantBits = (random.nextLong() and 0x3FFFFFFFFFFFFFFFL) or Long.MIN_VALUE
      return EventId(UUID(mostSignificantBits, leastSignificantBits).toString())
    }
  }
}
