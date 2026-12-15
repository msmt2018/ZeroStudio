package com.zerostudio.idea.flow.event.android.lifecycle

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LifecycleSubscriptionTest {
  @Test
  fun closeIsIdempotentAndCancelAndJoinWaitsForCompletion() = runBlocking {
    val job = Job()
    val subscription = LifecycleSubscription(job)

    assertTrue(subscription.isActive)
    subscription.close()
    subscription.close()
    subscription.cancelAndJoin()

    assertFalse(subscription.isActive)
    assertTrue(subscription.isCompleted)
  }

  @Test
  fun ownerCancellationCompletesTheHandle() = runBlocking {
    val owner = Job()
    val child = launch(owner) { kotlinx.coroutines.awaitCancellation() }
    val subscription = LifecycleSubscription(child)

    owner.cancelAndJoin()
    subscription.join()

    assertTrue(subscription.isCompleted)
    assertFalse(subscription.isActive)
  }
}
