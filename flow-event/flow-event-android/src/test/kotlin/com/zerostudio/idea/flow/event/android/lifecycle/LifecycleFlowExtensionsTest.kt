package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class LifecycleFlowExtensionsTest {
  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun collectionStopsRestartsAndEndsOnDestroy() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val owner = TestLifecycleOwner()
    owner.registry.currentState = Lifecycle.State.CREATED
    val collectionIds = AtomicInteger()
    val received = mutableListOf<Int>()
    val subscription = flow {
      emit(collectionIds.incrementAndGet())
      awaitCancellation()
    }.collectWithLifecycle(owner) { received += it }

    try {
      runCurrent()
      assertTrue(received.isEmpty())

      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertEquals(listOf(1), received)
      assertTrue(subscription.isActive)

      owner.registry.currentState = Lifecycle.State.CREATED
      runCurrent()
      assertEquals(listOf(1), received)
      assertFalse(subscription.isActive)

      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertEquals(listOf(1, 2), received)
      assertTrue(subscription.isActive)

      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      assertTrue(subscription.isCompleted)
      assertFalse(subscription.isActive)
      subscription.cancelAndJoin()
      advanceUntilIdle()
      assertEquals(listOf(1, 2), received)
    } finally {
      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      subscription.cancelAndJoin()
      Dispatchers.resetMain()
    }
  }

  private class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)

    override val lifecycle: Lifecycle
      get() = registry
  }
}
