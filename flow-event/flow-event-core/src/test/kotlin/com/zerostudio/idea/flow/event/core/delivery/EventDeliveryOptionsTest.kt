package com.zerostudio.idea.flow.event.core.delivery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class EventDeliveryOptionsTest {
  @Test
  fun defaultsDescribeBoundedSuspendingEphemeralBroadcast() {
    assertEquals(
      EventDeliveryOptions(
        mode = DeliveryMode.BROADCAST,
        reliability = ReliabilityLevel.EPHEMERAL,
        overflow = OverflowPolicy.SUSPEND,
        backpressure = BackpressurePolicy.SUSPEND,
        bufferCapacity = 64,
        replay = 0,
      ),
      EventDeliveryOptions(),
    )
    assertEquals(EventDeliveryOptions(), EventDeliveryOptions.Broadcast)
  }

  @Test
  fun predefinedOptionsMatchTheirDeliveryTopology() {
    assertEquals(DeliveryMode.WORK_QUEUE, EventDeliveryOptions.WorkQueue.mode)
    assertEquals(0, EventDeliveryOptions.WorkQueue.replay)
    assertEquals(DeliveryMode.STATE, EventDeliveryOptions.State.mode)
    assertEquals(ReliabilityLevel.STATE, EventDeliveryOptions.State.reliability)
    assertEquals(OverflowPolicy.CONFLATE, EventDeliveryOptions.State.overflow)
    assertEquals(BackpressurePolicy.NONE, EventDeliveryOptions.State.backpressure)
    assertEquals(1, EventDeliveryOptions.State.replay)
  }

  @Test
  fun rejectsNegativeCapacityAndReplay() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(bufferCapacity = -1)
    }
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(replay = -1)
    }
  }

  @Test
  fun rejectsBufferSizeOverflow() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(bufferCapacity = Int.MAX_VALUE, replay = 1)
    }
  }

  @Test
  fun workQueueCannotRequestBroadcastReplay() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(mode = DeliveryMode.WORK_QUEUE, replay = 1)
    }
  }

  @Test
  fun stateModeRequiresConflationAndNonSuspendingProducerPolicy() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(
        mode = DeliveryMode.STATE,
        reliability = ReliabilityLevel.STATE,
        overflow = OverflowPolicy.SUSPEND,
        backpressure = BackpressurePolicy.NONE,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(
        mode = DeliveryMode.STATE,
        reliability = ReliabilityLevel.STATE,
        overflow = OverflowPolicy.CONFLATE,
        backpressure = BackpressurePolicy.SUSPEND,
      )
    }
  }

  @Test
  fun stateReliabilityCannotBeAssignedToNonStateTopology() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDeliveryOptions(reliability = ReliabilityLevel.STATE)
    }
  }

  @Test
  fun reliabilityTaxonomyContainsPlannedLevels() {
    assertEquals(
      setOf(
        ReliabilityLevel.EPHEMERAL,
        ReliabilityLevel.STATE,
        ReliabilityLevel.ORDERED,
        ReliabilityLevel.DURABLE,
        ReliabilityLevel.ACKNOWLEDGED,
        ReliabilityLevel.REPLAYABLE,
      ),
      ReliabilityLevel.entries.toSet(),
    )
  }
}
