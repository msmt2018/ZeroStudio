package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallbackFlowAdapterTest {
  @Test
  fun registersPerCollectorAndUnregistersAfterCollectionCompletes() = runBlocking {
    var emit: ((Int) -> Boolean)? = null
    var unregisterCount = 0
    val flow = callbackFlowFromListener<Int> { callback ->
      emit = callback
      ListenerRegistration.once { unregisterCount++ }
    }

    val first = async { flow.take(2).toList() }
    assertTrue(checkNotNull(emit).invoke(1))
    assertTrue(checkNotNull(emit).invoke(2))

    assertEquals(listOf(1, 2), first.await())
    assertEquals(1, unregisterCount)
  }

  @Test
  fun cancellingCollectorUnregistersExactlyOnce() = runBlocking {
    var emit: ((Int) -> Boolean)? = null
    var unregisterCount = 0
    val flow = callbackFlowFromListener<Int> { callback ->
      emit = callback
      ListenerRegistration.once { unregisterCount++ }
    }

    val collector = async { flow.toList() }
    assertTrue(checkNotNull(emit).invoke(7))
    collector.cancel()
    collector.cancel()

    assertEquals(1, unregisterCount)
    assertFalse(checkNotNull(emit).invoke(8))
  }
}
