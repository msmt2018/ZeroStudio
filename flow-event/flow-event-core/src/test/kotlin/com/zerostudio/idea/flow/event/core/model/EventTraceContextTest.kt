package com.zerostudio.idea.flow.event.core.model

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.junit.Assert.assertEquals
import org.junit.Test

class EventTraceContextTest {
  @Test
  fun traceContextIsInheritedAndCanBeReplacedInChildContext() = runBlocking {
    val parent = EventTraceContext("trace-parent", "span-parent")
    val child = EventTraceContext("trace-child", "span-child")

    withContext(parent) {
      assertEquals(parent, coroutineContext[EventTraceContext])
      withContext(child) {
        assertEquals(child, coroutineContext[EventTraceContext])
      }
      assertEquals(parent, coroutineContext[EventTraceContext])
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun blankTraceIdIsRejected() {
    EventTraceContext(" ", "span")
  }

  @Test(expected = IllegalArgumentException::class)
  fun controlCharactersAreRejected() {
    EventTraceContext("trace\nvalue", "span")
  }
}
