package com.zerostudio.idea.flow.event.core.api

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventPublisherCapabilitiesTest {
  @Test
  fun inMemoryBackendDoesNotAdvertiseDurability() {
    assertFalse(EventPublisherCapabilities.IN_MEMORY_BROADCAST.durable)
  }

  @Test
  fun inMemoryDescriptorsAcceptTheFullConfiguredIntegerCapacityRange() {
    EventPublisherCapabilities.IN_MEMORY_BROADCAST.requireSupports(
      replay = true,
      bufferCapacity = Int.MAX_VALUE,
    )
    EventPublisherCapabilities.IN_MEMORY_SCOPED_BUS.requireSupports(
      orderedPerPartition = true,
      bufferCapacity = Int.MAX_VALUE,
    )
  }

  @Test
  fun capabilityDescriptorCanRepresentExternalDurableBackend() {
    val durableBackend = EventPublisherCapabilities(
      replay = true,
      lossyOverflow = true,
      orderedPerPartition = true,
      durable = true,
      maxBufferCapacity = 1_024,
    )

    durableBackend.requireSupports(
      replay = true,
      lossyOverflow = true,
      orderedPerPartition = true,
      durable = true,
      bufferCapacity = 1_024,
    )
    assertTrue(durableBackend.durable)
  }
}
