package com.zerostudio.idea.flow.event.core.model

import java.util.UUID
import java.util.concurrent.ThreadLocalRandom

@JvmInline
public value class EventId(public val value: String) {
  init {
    require(value.isNotBlank()) { "EventId must not be blank" }
  }

  public companion object {
    /**
     * Creates a collision-resistant process-local identity without SecureRandom on the hot path.
     *
     * Event IDs are correlation identifiers, not secrets or authentication tokens. UUID v4
     * variant/version bits are retained while random bits come from the per-thread generator.
     */
    public fun random(): EventId {
      val random = ThreadLocalRandom.current()
      val mostSignificantBits = (random.nextLong() and -0xF001L) or 0x4000L
      val leastSignificantBits = (random.nextLong() and 0x3FFFFFFFFFFFFFFFL) or Long.MIN_VALUE
      return EventId(UUID(mostSignificantBits, leastSignificantBits).toString())
    }
  }
}

@JvmInline
public value class CorrelationId(public val value: String) {
  init {
    require(value.isNotBlank()) { "CorrelationId must not be blank" }
  }
}

@JvmInline
public value class CausationId(public val value: String) {
  init {
    require(value.isNotBlank()) { "CausationId must not be blank" }
  }
}

@JvmInline
public value class ScopeId(public val value: String) {
  init {
    require(value.isNotBlank()) { "ScopeId must not be blank" }
  }
}

@JvmInline
public value class EventSequence(public val value: Long) {
  init {
    require(value >= 0) { "EventSequence must be non-negative" }
  }
}
