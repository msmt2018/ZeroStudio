package com.zerostudio.idea.flow.event.benchmark

import org.junit.Assert.assertEquals
import org.junit.Test

/** Concurrency and fan-out integrity tests for the multi-partition benchmark fixture. */
public class MultiPartitionConcurrentPublishBenchmarkSupportTest {
  @Test
  public fun concurrentPublishersDeliverEveryEventExactlyOnceToEveryCollector() {
    val configurations = listOf(
      1 to 1,
      4 to 1,
      4 to 4,
      8 to 1,
    )

    configurations.forEach { (hierarchyDepth, collectorsPerPartition) ->
      val support = MultiPartitionConcurrentPublishBenchmarkSupport(
        hierarchyDepth = hierarchyDepth,
        collectorsPerPartition = collectorsPerPartition,
        recordEventIds = true,
      )
      support.setUp()
      try {
        val publisherCount = 4
        val eventsPerPublisher = 100
        val totalEvents = publisherCount * eventsPerPublisher

        assertEquals(
          totalEvents,
          support.publishConcurrently(publisherCount, eventsPerPublisher),
        )

        val expectedEventIds = (0L until totalEvents.toLong()).toSet()
        val collectorReceipts = support.receivedEventIdsByCollector()
        assertEquals(hierarchyDepth * collectorsPerPartition, collectorReceipts.size)
        collectorReceipts.forEachIndexed { index, received ->
          assertEquals("Collector " + index + " received an incomplete event set", expectedEventIds, received)
          assertEquals(totalEvents, received.size)
        }
      } finally {
        support.tearDown()
      }
    }
  }
}
