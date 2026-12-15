package com.zerostudio.idea.editor.document.paging

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class PageLoadByteBudgetTest {
  @Test
  fun reservationIsAccountedAndReleasedExactlyOnce() = runBlocking {
    val budget = PageLoadByteBudget(128L)
    val reservation = budget.reserve(96L)

    assertEquals(32L, budget.availableBytes)
    assertEquals(96L, budget.statistics().reservedBytes)
    reservation.close()
    reservation.close()

    assertEquals(128L, budget.availableBytes)
    assertEquals(0L, budget.statistics().reservedBytes)
  }

  @Test
  fun queuedReservationsAreGrantedInFifoOrder() = runBlocking {
    val budget = PageLoadByteBudget(100L)
    val holder = budget.reserve(70L)
    val first = async { budget.reserve(70L) }
    yield()
    val second = async { budget.reserve(40L) }
    yield()

    assertFalse(first.isCompleted)
    assertFalse(second.isCompleted)
    holder.close()

    val firstReservation = first.await()
    assertEquals(70L, firstReservation.reservedBytes)
    assertFalse(second.isCompleted)
    firstReservation.close()

    val secondReservation = second.await()
    assertEquals(40L, secondReservation.reservedBytes)
    secondReservation.close()
    assertEquals(100L, budget.availableBytes)
  }

  @Test
  fun cancellationRemovesQueuedReservationWithoutConsumingBytes() = runBlocking {
    val budget = PageLoadByteBudget(64L)
    val holder = budget.reserve(64L)
    val waiting = launch { budget.reserve(32L).close() }
    yield()

    assertEquals(1, budget.statistics().queuedRequests)
    waiting.cancel(CancellationException("viewport was replaced"))
    waiting.join()
    assertEquals(0, budget.statistics().queuedRequests)
    assertEquals(64L, budget.statistics().reservedBytes)

    holder.close()
    assertEquals(64L, budget.availableBytes)
  }

  @Test
  fun reservationQueueHasAHardCapacity() = runBlocking {
    val budget = PageLoadByteBudget(100L, maximumQueuedRequests = 1)
    val holder = budget.reserve(100L)
    val queued = async { budget.reserve(50L) }
    yield()

    assertThrows(IllegalStateException::class.java) {
      runBlocking { budget.reserve(25L) }
    }
    assertEquals(1, budget.statistics().queuedRequests)
    queued.cancel()
    queued.join()
    holder.close()
  }

  @Test
  fun oversizedAndClosedBudgetRequestsFailFast() = runBlocking {
    val budget = PageLoadByteBudget(32L)
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { budget.reserve(33L) }
    }
    budget.close()
    assertThrows(IllegalStateException::class.java) {
      runBlocking { budget.reserve(1L) }
    }
    assertTrue(budget.statistics().isClosed)
  }
}
