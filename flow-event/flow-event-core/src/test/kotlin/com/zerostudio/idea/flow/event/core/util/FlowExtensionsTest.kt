package com.zerostudio.idea.flow.event.core.util

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.EventSequence
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class FlowExtensionsTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun mapPayloadProjectsEnvelopePayloads() = runBlocking {
    val scope = ScopeId("workspace:payload")
    val envelopes = listOf(envelope("topic", scope, 1, 10), envelope("topic", scope, 2, 20))

    assertEquals(listOf(10, 20), envelopes.asFlow().mapPayload().toList().map { it.value })
  }

  @Test
  fun filterScopeKeepsOnlyMatchingScope() = runBlocking {
    val alpha = ScopeId("project:alpha")
    val beta = ScopeId("project:beta")
    val envelopes = listOf(
      envelope("topic", alpha, 0, 1),
      envelope("topic", beta, 0, 2),
      envelope("topic", alpha, 1, 3),
    )

    assertEquals(
      listOf(1, 3),
      envelopes.asFlow().filterScope(alpha).toList().map { it.payload.value },
    )
  }

  @Test
  fun validatesContiguousSequencesPerTopicAndScope() = runBlocking {
    val scopeA = ScopeId("document:a")
    val scopeB = ScopeId("document:b")
    val envelopes = listOf(
      envelope("topic-a", scopeA, 4, 1),
      envelope("topic-a", scopeB, 10, 2),
      envelope("topic-a", scopeA, 5, 3),
      envelope("topic-b", scopeA, 0, 4),
      envelope("topic-a", scopeB, 11, 5),
    )

    assertEquals(5, envelopes.asFlow().validateContiguousSequences().toList().size)
  }

  @Test
  fun rejectsGapsDuplicatesAndMissingSequence() = runBlocking {
    val scope = ScopeId("document:ordered")
    val gap = assertThrows(EventSequenceViolationException::class.java) {
      runBlocking {
        listOf(envelope("topic", scope, 1, 1), envelope("topic", scope, 3, 2))
          .asFlow().validateContiguousSequences().toList()
      }
    }
    assertEquals(2L, gap.expectedSequence)
    assertEquals(3L, gap.actualSequence)

    val duplicate = assertThrows(EventSequenceViolationException::class.java) {
      runBlocking {
        listOf(envelope("topic", scope, 1, 1), envelope("topic", scope, 1, 2))
          .asFlow().validateContiguousSequences().toList()
      }
    }
    assertEquals(2L, duplicate.expectedSequence)
    assertEquals(1L, duplicate.actualSequence)

    val missing = assertThrows(EventSequenceViolationException::class.java) {
      runBlocking {
        listOf(envelope("topic", scope, null, 1))
          .asFlow().validateContiguousSequences().toList()
      }
    }
    assertNull(missing.actualSequence)
  }

  @Test
  fun validatesConfiguredInitialSequenceAndSequenceExhaustion() = runBlocking {
    val scope = ScopeId("document:initial")
    listOf(envelope("topic", scope, 50, 1))
      .asFlow().validateContiguousSequences(initialSequence = 50).toList()

    val exhausted = assertThrows(EventSequenceViolationException::class.java) {
      runBlocking {
        listOf(
          envelope("topic", scope, Long.MAX_VALUE, 1),
          envelope("topic", scope, Long.MAX_VALUE, 2),
        ).asFlow().validateContiguousSequences().toList()
      }
    }
    assertNull(exhausted.expectedSequence)
  }

  private fun envelope(
    topicId: String,
    scopeId: ScopeId,
    sequence: Long?,
    value: Int,
  ): EventEnvelope<Signal> = EventEnvelope(
    topicId = topicId,
    metadata = EventMetadata(
      source = "flow-extension-test",
      scopeId = scopeId,
      sequence = sequence?.let(::EventSequence),
    ),
    payload = Signal(value),
  )
}
