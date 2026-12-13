package com.zerostudio.idea.flow.event.android.callback

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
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

    val collector = launch { flow.collect { } }
    while (emit == null) kotlinx.coroutines.yield()
    assertTrue(checkNotNull(emit).invoke(7))
    collector.cancelAndJoin()

    assertEquals(1, unregisterCount)
    assertFalse(checkNotNull(emit).invoke(8))
  }

  @Test
  fun fullCallbackBufferFailsInsteadOfSilentlyDroppingEvents() = runBlocking {
    var emit: ((Int) -> Boolean)? = null
    val received = CompletableDeferred<Unit>()
    val result = async {
      try {
        callbackFlowFromListener<Int>(capacity = 1) { callback ->
          emit = callback
          ListenerRegistration.once { }
        }.collect {
          received.complete(Unit)
          awaitCancellation()
        }
        false
      } catch (_: CallbackFlowOverflowException) {
        true
      }
    }

    while (emit == null) kotlinx.coroutines.yield()
    assertTrue(checkNotNull(emit).invoke(1))
    received.await()
    assertTrue(checkNotNull(emit).invoke(2))
    assertFalse(checkNotNull(emit).invoke(3))
    assertTrue(result.await())
  }
}
