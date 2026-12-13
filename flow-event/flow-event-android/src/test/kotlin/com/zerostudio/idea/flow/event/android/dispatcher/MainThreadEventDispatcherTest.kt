package com.zerostudio.idea.flow.event.android.dispatcher

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.dispatch.EventDispatchResult
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainThreadEventDispatcherTest {
  private data class Signal(val value: Int) : Event

  @Test
  fun returnsSuccessfulDispatchResult() = runBlocking {
    val scope = ScopeId("test:main-dispatch")
    val envelope = EventEnvelope(
      topicId = "test.main",
      metadata = EventMetadata(source = "test", scopeId = scope),
      payload = Signal(9),
    )
    var received = 0

    val result = MainThreadEventDispatcher(Dispatchers.Unconfined).dispatch(envelope) {
      received = it.payload.value
    }

    assertEquals(9, received)
    assertTrue(result is EventDispatchResult.Dispatched)
    assertEquals(envelope.metadata.eventId, result.eventId)
  }

  @Test
  fun returnsHandlerExceptionWithoutSwallowingCancellation() = runBlocking {
    val scope = ScopeId("test:main-dispatch-failure")
    val envelope = EventEnvelope(
      topicId = "test.main.failure",
      metadata = EventMetadata(source = "test", scopeId = scope),
      payload = Signal(1),
    )

    val result = MainThreadEventDispatcher(Dispatchers.Unconfined).dispatch(envelope) {
      error("handler failed")
    }
    assertTrue(result is EventDispatchResult.Failed)

    try {
      MainThreadEventDispatcher(Dispatchers.Unconfined).dispatch(envelope) {
        throw CancellationException("cancel")
      }
      throw AssertionError("Cancellation must propagate")
    } catch (expected: CancellationException) {
      assertEquals("cancel", expected.message)
    }
  }
}
