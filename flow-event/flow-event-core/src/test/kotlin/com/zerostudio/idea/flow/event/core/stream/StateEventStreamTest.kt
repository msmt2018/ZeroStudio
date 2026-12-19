package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StateEventStreamTest {
  @Test
  fun asFlowHidesTheStateFlowRuntimeType() {
    val stream = StateEventStream(1)
    val plainFlow = stream.asFlow()

    assertTrue(plainFlow !is kotlinx.coroutines.flow.StateFlow<*>)
  }


  @Test
  fun exposesCurrentValueAndAtomicUpdates() = runBlocking {
    val stream = StateEventStream(1)
    stream.update { it + 1 }
    assertEquals(2, stream.value)
    assertEquals(2, stream.state.first())
    assertTrue(stream.compareAndSet(2, 3))
    assertFalse(stream.compareAndSet(2, 4))
    assertEquals(3, stream.value)
  }
}
