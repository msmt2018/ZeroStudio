package com.zerostudio.idea.flow.event.android.callback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

class CallbackRegistrationGuardTest {
  @Test
  fun closeBeforeRegistrationAttachmentReleasesLateRegistration() {
    val guard = CallbackRegistrationGuard()
    val closeCount = AtomicInteger()

    guard.close()
    guard.attach(ListenerRegistration { closeCount.incrementAndGet() })
    guard.close()

    assertEquals(1, closeCount.get())
  }

  @Test
  fun concurrentCloseAndAttachStillUnregisterExactlyOnce() {
    val guard = CallbackRegistrationGuard()
    val closeCount = AtomicInteger()
    val attachmentReady = CountDownLatch(1)
    val finishAttachment = CountDownLatch(1)
    val closer = thread {
      check(attachmentReady.await(5, TimeUnit.SECONDS))
      guard.close()
    }
    val attacher = thread {
      attachmentReady.countDown()
      check(finishAttachment.await(5, TimeUnit.SECONDS))
      guard.attach(ListenerRegistration { closeCount.incrementAndGet() })
    }

    finishAttachment.countDown()
    closer.join(TimeUnit.SECONDS.toMillis(5))
    attacher.join(TimeUnit.SECONDS.toMillis(5))
    assertFalse(closer.isAlive)
    assertFalse(attacher.isAlive)
    guard.close()

    assertEquals(1, closeCount.get())
  }

  @Test
  fun rejectsMultipleRegistrationsAndKeepsFirstOwnedHandle() {
    val guard = CallbackRegistrationGuard()
    val closeCount = AtomicInteger()
    guard.attach(ListenerRegistration { closeCount.incrementAndGet() })
    var rejected = false
    try {
      guard.attach(ListenerRegistration { closeCount.incrementAndGet() })
    } catch (_: IllegalStateException) {
      rejected = true
    }

    assertTrue(rejected)
    assertEquals(1, closeCount.get())
    guard.close()
    assertEquals(2, closeCount.get())
  }
}
