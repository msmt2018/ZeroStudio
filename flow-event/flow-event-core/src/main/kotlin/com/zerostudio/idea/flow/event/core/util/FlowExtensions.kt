package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

/** Projects an event envelope stream to its immutable payloads. */
public fun <T : Event> Flow<EventEnvelope<T>>.mapPayload(): Flow<T> =
  map { envelope -> envelope.payload }

/** Filters a merged envelope stream to one explicit scope. */
public fun <T : Event> Flow<EventEnvelope<T>>.filterScope(
  scopeId: ScopeId,
): Flow<EventEnvelope<T>> = filter { envelope ->
  envelope.metadata.scopeId == scopeId
}

/**
 * Validates monotonically contiguous sequence numbers independently for each topic/scope pair.
 *
 * The first sequence in each partition is accepted as its baseline unless [initialSequence] is
 * supplied. A missing sequence, duplicate, gap, or out-of-order envelope terminates collection
 * with [EventSequenceViolationException]. This operator is intended for ordered streams; it must
 * not be applied to conflated state streams or streams whose contract permits sequence gaps.
 *
 * Validation state is local to each collection, so concurrent collectors do not share mutable
 * sequence tracking.
 */
public fun <T : Event> Flow<EventEnvelope<T>>.validateContiguousSequences(
  initialSequence: Long? = null,
): Flow<EventEnvelope<T>> {
  require(initialSequence == null || initialSequence >= 0L) {
    "initialSequence must be non-negative"
  }

  return flow {
    val expectedByPartition = HashMap<PartitionKey, Long?>()
    collect { envelope ->
      val actual = envelope.metadata.sequence?.value
        ?: throw EventSequenceViolationException(
          topicId = envelope.topicId,
          scopeId = envelope.metadata.scopeId,
          expectedSequence = expectedByPartition[PartitionKey(envelope.topicId, envelope.metadata.scopeId)],
          actualSequence = null,
        )
      val key = PartitionKey(envelope.topicId, envelope.metadata.scopeId)
      val hasPrevious = expectedByPartition.containsKey(key)
      val expected = if (hasPrevious) expectedByPartition[key] else initialSequence

      if (hasPrevious && expected == null) {
        throw EventSequenceViolationException(
          topicId = envelope.topicId,
          scopeId = envelope.metadata.scopeId,
          expectedSequence = null,
          actualSequence = actual,
        )
      }
      if (expected != null && actual != expected) {
        throw EventSequenceViolationException(
          topicId = envelope.topicId,
          scopeId = envelope.metadata.scopeId,
          expectedSequence = expected,
          actualSequence = actual,
        )
      }

      expectedByPartition[key] = if (actual == Long.MAX_VALUE) null else actual + 1L
      emit(envelope)
    }
  }
}

private data class PartitionKey(
  val topicId: String,
  val scopeId: ScopeId,
)

/** Raised when an ordered event stream contains a missing or non-contiguous sequence. */
public class EventSequenceViolationException(
  public val topicId: String,
  public val scopeId: ScopeId,
  public val expectedSequence: Long?,
  public val actualSequence: Long?,
) : IllegalStateException(
  buildString {
    append("Non-contiguous event sequence for topic '")
    append(topicId)
    append("' in scope '")
    append(scopeId.value)
    append("': expected ")
    append(expectedSequence?.toString() ?: "<next sequence unavailable>")
    append(", received ")
    append(actualSequence?.toString() ?: "<missing>")
  },
)
