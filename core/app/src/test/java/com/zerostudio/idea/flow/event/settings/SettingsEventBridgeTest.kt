package com.zerostudio.idea.flow.event.settings

import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.contracts.common.SettingKey
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceChanged
import com.zerostudio.idea.flow.event.contracts.settings.PreferenceRemoved
import com.zerostudio.idea.flow.event.contracts.settings.SettingsEvent
import com.zerostudio.idea.flow.event.contracts.settings.SettingsSnapshotChanged
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import com.zerostudio.idea.managers.PreferenceFlowEventSink
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsEventBridgeTest {
  @Test
  fun coalescesOverflowedMutationsIntoARevisionedSnapshot() = runBlocking {
    val bus = InMemoryEventBus()
    val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runtime =
      ApplicationEventRuntime(
        bus = bus,
        parentScope = parentScope,
        shutdownBus = { bus.close() },
        releaseScope = { scopeId -> bus.releaseScope(scopeId) },
      )
    val bridge = SettingsEventBridge(runtime)
    val attached = CompletableDeferred<PreferenceFlowEventSink>()
    val firstEventStarted = CompletableDeferred<Unit>()
    val releaseFirstEvent = CompletableDeferred<Unit>()
    val received = Channel<SettingsEvent>(Channel.UNLIMITED)
    val bridgeJob =
      launch {
        bridge.run(
          setPreferenceFlowEventSink = { sink -> if (sink != null) attached.complete(sink) },
          onEvent = { event ->
            if (event == PreferenceChanged(SettingKey("blocker"), ContractRevision(1L))) {
              firstEventStarted.complete(Unit)
              releaseFirstEvent.await()
            }
            received.send(event)
          },
        )
      }

    try {
      val sink = withTimeout(TEST_TIMEOUT_MILLIS) { attached.await() }
      sink.onPreferenceChanged("blocker")
      withTimeout(TEST_TIMEOUT_MILLIS) { firstEventStarted.await() }

      repeat(130) { index -> sink.onPreferenceChanged("pending.$index") }
      releaseFirstEvent.complete(Unit)

      val delivered = mutableListOf<SettingsEvent>()
      withTimeout(TEST_TIMEOUT_MILLIS) {
        while (delivered.none { it is SettingsSnapshotChanged }) {
          delivered += received.receive()
        }
      }
      val snapshot = delivered.last() as SettingsSnapshotChanged
      val lastDeliveredMutationRevision =
        delivered.filterIsInstance<PreferenceChanged>().maxOf { it.revision.value }
      assertTrue(snapshot.revision.value > lastDeliveredMutationRevision)
    } finally {
      releaseFirstEvent.complete(Unit)
      bridgeJob.cancelAndJoin()
      runtime.close()
      parentScope.cancel()
      received.close()
    }
  }

  @Test
  fun publishesPreferenceMutationsAndDetachesSinkWhenCancelled() = runBlocking {
    val bus = InMemoryEventBus()
    val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runtime =
      ApplicationEventRuntime(
        bus = bus,
        parentScope = parentScope,
        shutdownBus = { bus.close() },
        releaseScope = { scopeId -> bus.releaseScope(scopeId) },
      )
    val bridge = SettingsEventBridge(runtime)
    val attached = CompletableDeferred<PreferenceFlowEventSink>()
    val received = Channel<SettingsEvent>(Channel.UNLIMITED)
    val currentSink = AtomicReference<PreferenceFlowEventSink?>()
    val bridgeJob =
      launch {
        bridge.run(
          setPreferenceFlowEventSink = { sink ->
            currentSink.set(sink)
            if (sink != null) attached.complete(sink)
          },
          onEvent = { event -> received.send(event) },
        )
      }

    try {
      val sink = withTimeout(TEST_TIMEOUT_MILLIS) { attached.await() }

      sink.onPreferenceChanged("editor.font-size")
      assertEquals(
        PreferenceChanged(SettingKey("editor.font-size"), ContractRevision(1L)),
        withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() },
      )

      sink.onPreferenceRemoved("editor.font-size")
      assertEquals(
        PreferenceRemoved(SettingKey("editor.font-size"), ContractRevision(2L)),
        withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() },
      )
    } finally {
      bridgeJob.cancelAndJoin()
      runtime.close()
      parentScope.cancel()
      received.close()
    }

    assertNull(currentSink.get())
  }

  private companion object {
    const val TEST_TIMEOUT_MILLIS = 2_000L
  }
}
