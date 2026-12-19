package com.zerostudio.idea.flow.event.core.api

import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.delivery.RejectionReason
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

class EventStreamTest {
  private data class Signal(val value: Int) : Event

  private class RecordingEndpoint : EventPublisher, EventSubscriber {
    var publishedTopic: EventTopic<*>? = null
    var publishedEvent: Event? = null
    var publishedMetadata: EventMetadata? = null
    var subscribedTopic: EventTopic<*>? = null
    var subscribedScope: ScopeId? = null

    override suspend fun <T : Event> publish(
      topic: EventTopic<T>,
      event: T,
      metadata: EventMetadata,
    ): DeliveryResult {
      publishedTopic = topic
      publishedEvent = event
      publishedMetadata = metadata
      return DeliveryResult.Accepted(1)
    }

    override fun <T : Event> tryPublish(
      topic: EventTopic<T>,
      event: T,
      metadata: EventMetadata,
    ): DeliveryResult {
      publishedTopic = topic
      publishedEvent = event
      publishedMetadata = metadata
      return DeliveryResult.Rejected(RejectionReason.BUFFER_FULL)
    }

    override fun <T : Event> events(
      topic: EventTopic<T>,
      scopeId: ScopeId,
    ): Flow<EventEnvelope<T>> {
      subscribedTopic = topic
      subscribedScope = scopeId
      return emptyFlow()
    }
  }

  @Test
  fun topicFactoryAcceptsAJavaStyleClassToken() {
    val topic = EventTopic.of("test.java-topic-factory", Signal::class.java, 4)

    assertEquals("test.java-topic-factory", topic.id)
    assertEquals(Signal::class.java, topic.eventClass)
    assertEquals(4, topic.schemaVersion)
  }

  @Test
  fun boundStreamPinsTopicAndScopeForAllOperations() = runBlocking {
    val endpoint = RecordingEndpoint()
    val topic = EventTopic.of<Signal>("test.bound-stream")
    val scope = ScopeId("project:bound-stream")
    val metadata = EventMetadata(source = "test", scopeId = scope)
    val event = Signal(17)
    val stream = endpoint.asEventStream(topic, scope, endpoint)

    assertSame(topic, stream.topic)
    assertEquals(scope, stream.scopeId)
    assertEquals(DeliveryResult.Accepted(1), stream.publish(event, metadata))
    assertSame(topic, endpoint.publishedTopic)
    assertSame(event, endpoint.publishedEvent)
    assertSame(metadata, endpoint.publishedMetadata)

    assertEquals(
      DeliveryResult.Rejected(RejectionReason.BUFFER_FULL),
      stream.tryPublish(event, metadata),
    )
    stream.events().collect { fail("The test endpoint must return an empty flow") }
    assertSame(topic, endpoint.subscribedTopic)
    assertEquals(scope, endpoint.subscribedScope)
  }

  @Test
  fun boundStreamRejectsMetadataFromAnotherScopeBeforePublishing() = runBlocking {
    val endpoint = RecordingEndpoint()
    val topic = EventTopic.of<Signal>("test.bound-stream-scope")
    val boundScope = ScopeId("project:bound")
    val foreignScope = ScopeId("project:foreign")
    val stream = endpoint.asEventStream(topic, boundScope, endpoint)

    try {
      stream.publish(
        Signal(1),
        EventMetadata(source = "test", scopeId = foreignScope),
      )
      fail("Expected a mismatched scope to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertEquals(null, endpoint.publishedEvent)
    }

    try {
      stream.tryPublish(
        Signal(2),
        EventMetadata(source = "test", scopeId = foreignScope),
      )
      fail("Expected a mismatched scope to be rejected")
    } catch (expected: IllegalArgumentException) {
      assertEquals(null, endpoint.publishedEvent)
    }
  }
}
