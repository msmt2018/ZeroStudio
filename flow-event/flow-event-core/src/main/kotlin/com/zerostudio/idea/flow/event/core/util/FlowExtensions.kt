package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach

/**
 * Type-safe operators for working with event envelopes without changing upstream delivery
 * semantics. These operators remain cold and sequential; they do not launch coroutines, change
 * dispatchers, introduce buffering, or detach work from the collecting scope.
 */

/**
 * Fails fast when an upstream envelope violates the expected topic or schema contract.
 *
 * This is intended at adapter boundaries where a Flow may originate from an untyped or external
 * publisher. It does not silently discard malformed events.
 */
public fun <T : Event> Flow<EventEnvelope<T>>.validateFor(
  topic: EventTopic<T>,
): Flow<EventEnvelope<T>> = map { envelope ->
  EventValidation.validateEnvelope(topic, envelope)
  envelope
}

/** Projects envelopes to their immutable event payloads without adding buffering or concurrency. */
public fun <T : Event> Flow<EventEnvelope<T>>.mapPayload(): Flow<T> =
  map { envelope -> envelope.payload }

/** Applies a suspending payload predicate while retaining the original envelope. */
public fun <T : Event> Flow<EventEnvelope<T>>.filterPayload(
  predicate: suspend (T) -> Boolean,
): Flow<EventEnvelope<T>> = filter { envelope -> predicate(envelope.payload) }

/** Retains only events emitted for the exact requested scope identity. */
public fun <T : Event> Flow<EventEnvelope<T>>.filterScope(
  scopeId: ScopeId,
): Flow<EventEnvelope<T>> = filter { envelope -> envelope.metadata.scopeId == scopeId }

/** Performs a suspending side effect on each payload while preserving the original envelope. */
public fun <T : Event> Flow<EventEnvelope<T>>.onEachPayload(
  action: suspend (T) -> Unit,
): Flow<EventEnvelope<T>> = onEach { envelope -> action(envelope.payload) }
