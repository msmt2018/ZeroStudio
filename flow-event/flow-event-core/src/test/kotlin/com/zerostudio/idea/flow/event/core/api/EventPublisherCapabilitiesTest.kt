package com.zerostudio.idea.flow.event.core.api

import org.junit.Assert.assertThrows
import org.junit.Test

class EventPublisherCapabilitiesTest {
  @Test
  fun inMemoryCapabilitiesNeverAdvertiseDurability() {
    assertThrows(IllegalArgumentException::class.java) {
      EventPublisherCapabilities(
        replay = false,
        lossyOverflow = false,
        orderedPerPartition = true,
        durable = true,
        maxBufferCapacity = 64,
      )
    }
  }

  @Test
  fun rejectsUnsupportedCapabilitiesAndBufferCapacity() {
    val capabilities = EventPublisherCapabilities.IN_MEMORY_BROADCAST

    assertThrows(IllegalArgumentException::class.java) {
      capabilities.requireSupports(replay = true)
    }
    assertThrows(IllegalArgumentException::class.java) {
      capabilities.requireSupports(durable = true)
    }
    assertThrows(IllegalArgumentException::class.java) {
      capabilities.requireSupports(bufferCapacity = capabilities.maxBufferCapacity + 1)
    }
  }
}
