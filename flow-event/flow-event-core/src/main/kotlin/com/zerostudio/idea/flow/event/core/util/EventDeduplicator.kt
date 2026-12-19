package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import java.util.LinkedHashMap

/**
 * Thread-safe bounded sliding-window deduplicator for event identities.
 *
 * This in-memory filter is not durable idempotency or an exactly-once delivery guarantee.
 */
public class EventDeduplicator(
  public val maxRetained: Int,
) {
  private val retained = LinkedHashMap<EventId, Unit>()

  init {
    require(maxRetained > 0) { "maxRetained must be positive" }
  }

  /** Returns true only when [eventId] was not present in the retained window. */
  @Synchronized
  public fun firstOccurrence(eventId: EventId): Boolean {
    if (retained.containsKey(eventId)) return false
    retained[eventId] = Unit
    if (retained.size > maxRetained) {
      val iterator = retained.entries.iterator()
      if (iterator.hasNext()) {
        iterator.next()
        iterator.remove()
      }
    }
    return true
  }

  /** Number of identities currently retained in the bounded window. */
  public fun size(): Int = synchronized(this) { retained.size }

  /** Clears the retained window. */
  @Synchronized
  public fun clear() {
    retained.clear()
  }
}

/**
 * Filters duplicate event identities within one bounded per-collection sliding window.
 *
 * Each collection gets an independent deduplicator. This operator preserves the first occurrence
 * and upstream order; it does not provide durable idempotency across process restarts.
 */
public fun <T : Event> Flow<EventEnvelope<T>>.distinctByEventId(
  maxRetained: Int,
): Flow<EventEnvelope<T>> {
  require(maxRetained > 0) { "maxRetained must be positive" }
  return flow {
    val deduplicator = EventDeduplicator(maxRetained)
    collect { envelope ->
      if (deduplicator.firstOccurrence(envelope.metadata.eventId)) emit(envelope)
    }
  }
}
