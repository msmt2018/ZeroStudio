package com.zerostudio.idea.flow.event.core.internal

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryEventBusTest {
  private data class TestEvent(val value: Int) : Event

  @Test
  fun publishIsScopeFilteredAndDeliveredToCollector() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<TestEvent>("test.event")
    val scope = ScopeId("project:alpha")
    val received = async { bus.events(topic, scope).first() }
    while (bus.subscriberCount(topic, scope) == 0) yield()

    val result = bus.publish(topic, TestEvent(7), EventMetadata(source = "test", scopeId = scope))
    assertTrue(result is DeliveryResult.Accepted)
    assertEquals(7, received.await().payload.value)
    bus.close()
  }

  @Test
  fun publishWithoutCollectorsReportsNoSubscribers() = runBlocking {
    val bus = InMemoryEventBus()
    val result = bus.publish(
      EventTopic.of<TestEvent>("test.event"),
      TestEvent(1),
      EventMetadata(source = "test", scopeId = ScopeId("workspace:one")),
    )
    assertEquals(DeliveryResult.NoSubscribers, result)
    assertEquals(0, bus.activePartitionCount)
    bus.close()
  }

  @Test
  fun topicIdCannotBeReusedWithDifferentSchemaVersion() = runBlocking {
    val bus = InMemoryEventBus()
    val topicV1 = EventTopic("test.schema-version", TestEvent::class.java, schemaVersion = 1)
    val topicV2 = EventTopic("test.schema-version", TestEvent::class.java, schemaVersion = 2)

    assertEquals(
      DeliveryResult.NoSubscribers,
      bus.tryPublish(topicV1, TestEvent(1), EventMetadata(source = "test", scopeId = ScopeId("scope"))),
    )

    try {
      bus.tryPublish(
        topicV2,
        TestEvent(2),
        EventMetadata(source = "test", scopeId = ScopeId("scope"), schemaVersion = 2),
      )
      throw AssertionError("Expected a topic schema collision")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("schema"))
    }
    bus.close()
  }

  @Test
  fun publishingToManyInactiveScopesDoesNotAllocateSharedFlowPartitions() = runBlocking {
    val bus = InMemoryEventBus()
    val topic = EventTopic.of<TestEvent>("test.inactive-scopes")

    repeat(1_000) { index ->
      val result = bus.tryPublish(
        topic,
        TestEvent(index),
        EventMetadata(source = "test", scopeId = ScopeId("document:$index")),
      )
      assertEquals(DeliveryResult.NoSubscribers, result)
    }

    assertEquals(0, bus.activePartitionCount)
    bus.close()
  }

  @Test
  fun topicIdCannotBeReusedWithDifferentEventType() = runBlocking {
    data class OtherEvent(val value: String) : Event
    val bus = InMemoryEventBus()
    bus.tryPublish(
      EventTopic.of<TestEvent>("collision"),
      TestEvent(1),
      EventMetadata(source = "test", scopeId = ScopeId("scope")),
    )
    try {
      bus.tryPublish(
        EventTopic.of<OtherEvent>("collision"),
        OtherEvent("x"),
        EventMetadata(source = "test", scopeId = ScopeId("scope")),
      )
      throw AssertionError("Expected topic schema collision")
    } catch (expected: IllegalArgumentException) {
      assertTrue(expected.message.orEmpty().contains("already registered"))
    }
    bus.close()
  }
}
