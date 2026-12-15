package com.zerostudio.idea.flow.event.android.callback

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListenerRegistrationTest {
  @Test
  fun concurrentCloseInvokesUnregisterExactlyOnce() {
    val unregisterCount = AtomicInteger()
    val registration = ListenerRegistration.once { unregisterCount.incrementAndGet() }
    val workerCount = 12
    val ready = CountDownLatch(workerCount)
    val start = CountDownLatch(1)
    val finished = CountDownLatch(workerCount)
    val executor = Executors.newFixedThreadPool(workerCount)

    try {
      repeat(workerCount) {
        executor.execute {
          ready.countDown()
          try {
            check(start.await(5, TimeUnit.SECONDS))
            registration.close()
          } finally {
            finished.countDown()
          }
        }
      }

      assertTrue("workers did not become ready", ready.await(5, TimeUnit.SECONDS))
      start.countDown()
      assertTrue("workers did not finish", finished.await(5, TimeUnit.SECONDS))
      assertEquals(1, unregisterCount.get())
    } finally {
      executor.shutdownNow()
      assertTrue("executor did not terminate", executor.awaitTermination(5, TimeUnit.SECONDS))
    }
  }
}
