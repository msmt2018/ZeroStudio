package com.zerostudio.idea.flow.event.core.dispatch

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineName
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class EventDispatchersTest {
  @Test
  fun sequentialDispatcherReturnsSuccessfulOutcome() = runBlocking {
    val envelope = envelope()
    var handled = false

    val result = EventDispatchers.sequential().dispatch(envelope) {
      handled = true
    }

    assertTrue(handled)
    assertTrue(result is EventDispatchResult.Dispatched)
    assertEquals(envelope.topicId, result.topicId)
    assertEquals(envelope.metadata.eventId, result.eventId)
  }

  @Test
  fun handlerExceptionIsReturnedAsFailureWithoutLosingEventIdentity() = runBlocking {
    val envelope = envelope()
    val failure = IllegalStateException("handler failed")

    val result = EventDispatchers.sequential().dispatch(envelope) {
      throw failure
    }

    assertTrue(result is EventDispatchResult.Failed)
    result as EventDispatchResult.Failed
    assertSame(failure, result.cause)
    assertEquals(envelope.topicId, result.topicId)
    assertEquals(envelope.metadata.eventId, result.eventId)
  }

  @Test
  fun dispatcherRunsHandlerInTheRequestedContext() = runBlocking {
    var observedName: String? = null
    val result = EventDispatchers.sequential(CoroutineName("flow-event-handler"))
      .dispatch(envelope()) {
        observedName = kotlin.coroutines.coroutineContext[CoroutineName]?.name
      }

    assertTrue(result is EventDispatchResult.Dispatched)
    assertEquals("flow-event-handler", observedName)
  }

  @Test
  fun dispatcherRejectsAContextThatWouldReplaceTheStructuredJob() {
    assertThrows(IllegalArgumentException::class.java) {
      EventDispatchers.sequential(Job())
    }
  }

  @Test
  fun permitIsReleasedAfterHandlerFailure() = runBlocking {
    val dispatcher = EventDispatchers.sequential()
    val failed = dispatcher.dispatch(envelope()) {
      throw IllegalArgumentException("expected failure")
    }
    val next = dispatcher.dispatch(envelope(2)) {}

    assertTrue(failed is EventDispatchResult.Failed)
    assertTrue(next is EventDispatchResult.Dispatched)
  }

  @Test
  fun fatalErrorsAreNotConvertedToHandlerFailures() = runBlocking {
    val fatal = AssertionError("fatal handler error")
    var observed: AssertionError? = null

    try {
      EventDispatchers.sequential().dispatch(envelope()) {
        throw fatal
      }
    } catch (failure: AssertionError) {
      observed = failure
    }

    assertSame(fatal, observed)
  }

  @Test
  fun cancellationIsPropagatedInsteadOfConvertedToFailure() = runBlocking {
    val cancellation = CancellationException("consumer cancelled")
    var observed: CancellationException? = null

    try {
      EventDispatchers.sequential().dispatch(envelope()) {
        throw cancellation
      }
    } catch (failure: CancellationException) {
      observed = failure
    }

    assertSame(cancellation, observed)
  }

  @Test
  fun concurrentDispatcherNeverExceedsConfiguredParallelism() = runBlocking {
    val dispatcher = EventDispatchers.concurrent(parallelism = 3)
    val active = AtomicInteger()
    val maximum = AtomicInteger()
    val jobs = List(12) {
      async {
        dispatcher.dispatch(envelope(it)) {
          val now = active.incrementAndGet()
          maximum.updateAndGet { previous -> maxOf(previous, now) }
          try {
            delay(10)
          } finally {
            active.decrementAndGet()
          }
        }
      }
    }

    val results = jobs.map { it.await() }

    assertEquals(12, results.count { it is EventDispatchResult.Dispatched })
    assertTrue(maximum.get() in 2..3)
    assertEquals(0, active.get())
  }

  @Test
  fun concurrentDispatcherRejectsNonPositiveParallelism() {
    try {
      EventDispatchers.concurrent(0)
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }

  @Test
  fun onePermitConcurrentDispatcherSerializesCalls() = runBlocking {
    val dispatcher = EventDispatchers.concurrent(parallelism = 1)
    val active = AtomicInteger()
    val maximum = AtomicInteger()
    val jobs = List(6) {
      async {
        dispatcher.dispatch(envelope(it)) {
          val now = active.incrementAndGet()
          maximum.updateAndGet { previous -> maxOf(previous, now) }
          try {
            delay(5)
          } finally {
            active.decrementAndGet()
          }
        }
      }
    }

    jobs.forEach { it.await() }
    assertEquals(1, maximum.get())
  }

  private fun envelope(value: Int = 1): EventEnvelope<TestEvent> =
    EventEnvelope(
      topicId = "test.dispatch",
      metadata = EventMetadata(
        source = "EventDispatchersTest",
        scopeId = ScopeId("test"),
      ),
      payload = TestEvent(value),
    )

  private data class TestEvent(val value: Int) : Event
}
