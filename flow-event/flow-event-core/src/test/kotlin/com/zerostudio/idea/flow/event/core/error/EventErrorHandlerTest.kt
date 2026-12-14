package com.zerostudio.idea.flow.event.core.error

import com.zerostudio.idea.flow.event.core.model.EventId
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertSame
import org.junit.Test

/** Verifies the suspend error-handler contract does not swallow callback failures or cancellation. */
public class EventErrorHandlerTest {
  private fun failure(): SubscriberFailure =
    SubscriberFailure(
      topicId = "editor.analysis.failed",
      eventId = EventId("event.error-handler.1"),
      scopeId = ScopeId("document:error-handler"),
      eventSource = "analysis-runtime",
      occurredAt = Instant.EPOCH,
      failedAt = Instant.EPOCH,
      cause = IllegalStateException("analysis failed"),
    )

  @Test
  public fun handlerReceivesTheOriginalFailureRecord() = runBlocking {
    val expected = failure()
    var received: SubscriberFailure? = null
    val handler = EventErrorHandler { received = it }
    handler.handle(expected)
    assertSame(expected, received)
  }

  @Test
  public fun callbackExceptionPropagatesToSubscriptionOwner() = runBlocking {
    val expected = IllegalStateException("error reporter unavailable")
    val handler = EventErrorHandler { throw expected }
    val thrown = try {
      handler.handle(failure())
      error("Expected callback exception to propagate")
    } catch (actual: IllegalStateException) {
      actual
    }
    assertSame(expected, thrown)
  }

  @Test
  public fun cancellationExceptionPropagatesUnchanged() = runBlocking {
    val expected = CancellationException("reporting cancelled")
    val handler = EventErrorHandler { throw expected }
    val thrown = try {
      handler.handle(failure())
      error("Expected cancellation to propagate")
    } catch (actual: CancellationException) {
      actual
    }
    assertSame(expected, thrown)
  }
}
