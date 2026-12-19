package com.zerostudio.idea.flow.event.runtime.subscription

import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionGroupTest {
  @Test
  fun closeCancelsAllOwnedSubscriptionsAndIsIdempotent() = runBlocking {
    val group = SubscriptionGroup()
    val first = SupervisorJob()
    val second = SupervisorJob()

    group.add(SubscriptionHandle.from(first))
    group.add(SubscriptionHandle.from(second))
    assertEquals(2, group.size)

    group.close()
    group.close()

    assertFalse(first.isActive)
    assertFalse(second.isActive)
    assertEquals(0, group.size)
  }

  @Test
  fun completedSubscriptionIsRemovedAndDoesNotInflateSize() = runBlocking {
    val group = SubscriptionGroup()
    val first = SupervisorJob()
    val second = SupervisorJob()

    group.add(SubscriptionHandle.from(first))
    group.add(SubscriptionHandle.from(second))
    assertEquals(2, group.size)

    first.complete()

    assertEquals(1, group.size)
    assertTrue(second.isActive)

    second.cancel()
    assertEquals(0, group.size)
  }

  @Test
  fun alreadyCompletedSubscriptionIsNotRetained() = runBlocking {
    val group = SubscriptionGroup()
    val completed = SupervisorJob()
    completed.complete()

    group.add(SubscriptionHandle.from(completed))

    assertEquals(0, group.size)
    group.close()
  }

  @Test
  fun legacySubscriptionHandleImplementationsRemainSupported() = runBlocking {
    val group = SubscriptionGroup()
    val legacy = object : SubscriptionHandle {
      var completed = false

      override fun start(): Boolean = false
      override val isActive: Boolean get() = !completed
      override val isCompleted: Boolean get() = completed
      override suspend fun join() = Unit
      override suspend fun cancelAndJoin() { completed = true }
      override fun close() { completed = true }
    }

    group.add(legacy)
    assertEquals(1, group.size)

    legacy.completed = true

    assertEquals(0, group.size)
    group.close()
  }

  @Test
  fun subscriptionAddedAfterCloseIsCancelledAndRejected() = runBlocking {
    val group = SubscriptionGroup()
    val job = SupervisorJob()
    val handle = SubscriptionHandle.from(job)
    group.close()

    try {
      group.add(handle)
      throw AssertionError("Expected adding to a closed group to fail")
    } catch (_: IllegalStateException) {
      assertTrue(job.isCancelled)
    }
  }
}
