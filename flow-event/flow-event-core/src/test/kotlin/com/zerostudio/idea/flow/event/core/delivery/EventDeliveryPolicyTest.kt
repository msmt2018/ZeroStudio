package com.zerostudio.idea.flow.event.core.delivery

import org.junit.Assert.assertEquals
import org.junit.Test

class EventDeliveryPolicyTest {
  @Test
  fun deliveryModesRepresentDistinctConsumptionTopologies() {
    assertEquals(
      setOf(DeliveryMode.BROADCAST, DeliveryMode.WORK_QUEUE, DeliveryMode.STATE),
      DeliveryMode.entries.toSet(),
    )
  }

  @Test
  fun overflowPoliciesCoverPlannedLossAndRecoverySemantics() {
    assertEquals(
      setOf(
        OverflowPolicy.SUSPEND,
        OverflowPolicy.DROP_OLDEST,
        OverflowPolicy.DROP_LATEST,
        OverflowPolicy.CONFLATE,
        OverflowPolicy.REJECT,
        OverflowPolicy.RESYNC,
      ),
      OverflowPolicy.entries.toSet(),
    )
  }

  @Test
  fun backpressurePoliciesRemainSeparateFromOverflowHandling() {
    assertEquals(
      setOf(
        BackpressurePolicy.SUSPEND,
        BackpressurePolicy.FAIL_FAST,
        BackpressurePolicy.NONE,
      ),
      BackpressurePolicy.entries.toSet(),
    )
  }
  @Test
  fun reliabilityLevelsAndRejectionReasonsCoverThePublicContract() {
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
    assertEquals(
      setOf(
        RejectionReason.CLOSED,
        RejectionReason.BUFFER_FULL,
        RejectionReason.PUBLISH_IN_PROGRESS,
        RejectionReason.REENTRANCY_LIMIT,
      ),
      RejectionReason.entries.toSet(),
    )
  }

}
