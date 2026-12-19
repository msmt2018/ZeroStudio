package com.zerostudio.idea.flow.event.android

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.android.callback.CallbackFlowOverflowException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LifecycleEventStreamTest {
  @Test
  fun coldFlowRegistersPerCollectorAndRemovesObserverAfterCompletion() = runBlocking {
    val lifecycle = TestLifecycle()
    val signals = async(start = CoroutineStart.UNDISPATCHED) {
      lifecycle.asEventFlow().take(2).toList()
    }

    assertEquals(1, lifecycle.observerCount)
    lifecycle.dispatch(Lifecycle.Event.ON_CREATE)
    lifecycle.dispatch(Lifecycle.Event.ON_START)

    val result = signals.await()
    assertEquals(
      listOf(Lifecycle.Event.ON_CREATE, Lifecycle.Event.ON_START),
      result.map { it.event },
    )
    assertEquals(Lifecycle.State.STARTED, result.last().stateAfterEvent)
    assertEquals(0, lifecycle.observerCount)
  }

  @Test
  fun destroyIsDeliveredBeforeTheFlowCompletes() = runBlocking {
    val lifecycle = TestLifecycle()
    val signals = async(start = CoroutineStart.UNDISPATCHED) {
      lifecycle.asEventFlow().toList()
    }

    lifecycle.dispatch(Lifecycle.Event.ON_CREATE)
    lifecycle.dispatch(Lifecycle.Event.ON_DESTROY)

    val result = signals.await()
    assertEquals(Lifecycle.Event.ON_DESTROY, result.last().event)
    assertEquals(Lifecycle.State.DESTROYED, result.last().stateAfterEvent)
    assertEquals(0, lifecycle.observerCount)
  }

  @Test
  fun onAnyIsNotExposedAsARealTransition() = runBlocking {
    val lifecycle = TestLifecycle()
    val signals = async(start = CoroutineStart.UNDISPATCHED) {
      lifecycle.asEventFlow().take(1).toList()
    }

    lifecycle.dispatch(Lifecycle.Event.ON_ANY)
    assertFalse(signals.isCompleted)
    lifecycle.dispatch(Lifecycle.Event.ON_CREATE)

    assertEquals(1, signals.await().size)
    assertEquals(0, lifecycle.observerCount)
  }


  @Test
  fun bufferOverflowFailsInsteadOfCompletingNormally() = runBlocking {
    val lifecycle = TestLifecycle()
    val firstEventReceived = CompletableDeferred<Unit>()
    val releaseCollector = CompletableDeferred<Unit>()
    val collector = async(start = CoroutineStart.UNDISPATCHED) {
      try {
        lifecycle.asEventFlow().collect {
          firstEventReceived.complete(Unit)
          releaseCollector.await()
        }
        null
      } catch (cause: Throwable) {
        cause
      }
    }

    lifecycle.dispatch(Lifecycle.Event.ON_CREATE)
    withTimeout(2_000L) { firstEventReceived.await() }
    repeat(256) { lifecycle.dispatch(Lifecycle.Event.ON_START) }

    // Release the active callback before awaiting collection failure; the collector must
    // return from its current handler to observe the channel's terminal overflow exception.
    releaseCollector.complete(Unit)
    val failure = withTimeout(2_000L) { collector.await() }

    assertTrue(failure is CallbackFlowOverflowException)
    assertEquals(0, lifecycle.observerCount)
  }

  @Test
  fun collectorCancellationRemovesItsObserver() = runBlocking {
    val lifecycle = TestLifecycle()
    val collector = launch(start = CoroutineStart.UNDISPATCHED) {
      lifecycle.asEventFlow().collect { }
    }

    assertEquals(1, lifecycle.observerCount)
    collector.cancelAndJoin()

    assertEquals(0, lifecycle.observerCount)
  }

  @Test
  fun collectionAfterDestroyCompletesWithoutWaitingForAnUnreplayableCallback() = runBlocking {
    val lifecycle = TestLifecycle()
    lifecycle.dispatch(Lifecycle.Event.ON_DESTROY)

    val signals = async(start = CoroutineStart.UNDISPATCHED) {
      lifecycle.asEventFlow().toList()
    }

    assertEquals(emptyList<LifecycleSignal>(), signals.await())
    assertEquals(0, lifecycle.observerCount)
  }

  private class TestLifecycle : Lifecycle() {
    private val observers = LinkedHashSet<LifecycleObserver>()
    private var state = Lifecycle.State.INITIALIZED

    override val currentState: Lifecycle.State
      get() = state

    val observerCount: Int
      get() = observers.size

    override fun addObserver(observer: LifecycleObserver) {
      observers += observer
    }

    override fun removeObserver(observer: LifecycleObserver) {
      observers -= observer
    }

    fun dispatch(event: Lifecycle.Event) {
      state = when (event) {
        Lifecycle.Event.ON_CREATE -> Lifecycle.State.CREATED
        Lifecycle.Event.ON_START -> Lifecycle.State.STARTED
        Lifecycle.Event.ON_RESUME -> Lifecycle.State.RESUMED
        Lifecycle.Event.ON_PAUSE -> Lifecycle.State.STARTED
        Lifecycle.Event.ON_STOP -> Lifecycle.State.CREATED
        Lifecycle.Event.ON_DESTROY -> Lifecycle.State.DESTROYED
        Lifecycle.Event.ON_ANY -> state
      }
      val owner = object : LifecycleOwner {
        override val lifecycle: Lifecycle = this@TestLifecycle
      }
      observers.toList().forEach { observer ->
        if (observer is LifecycleEventObserver) observer.onStateChanged(owner, event)
      }
    }
  }
}
