package com.zerostudio.idea.flow.event.android.connectivity

import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConnectivityMonitorTest {
  @Test
  fun emitsCurrentSnapshotAndUnregistersAfterFirst() = runBlocking {
    val initial = connectedWifi()
    val platform = FakeConnectivityPlatform(initial)

    val observed = ConnectivityMonitor(platform).states().first()

    assertEquals(initial, observed)
    assertEquals(1, platform.registrationCount.get())
    assertEquals(1, platform.unregistrationCount.get())
  }

  @Test
  fun callbackDuringRegistrationIsReconciledWithFreshSnapshot() = runBlocking {
    val latest = connectedWifi()
    val platform = FakeConnectivityPlatform(latest).apply {
      notifyDuringRegistration = true
    }

    assertEquals(latest, ConnectivityMonitor(platform).states().first())
    assertEquals(1, platform.unregistrationCount.get())
  }

  @Test
  fun emitsChangedSnapshotAndReleasesListenerOnCancellation() = runBlocking {
    val initial = NetworkConnectivityState.DISCONNECTED
    val connected = connectedWifi()
    val platform = FakeConnectivityPlatform(initial)
    val values = Channel<NetworkConnectivityState>(Channel.UNLIMITED)
    val collection = launch {
      ConnectivityMonitor(platform).states().collect { state -> values.send(state) }
    }

    try {
      assertEquals(initial, values.receive())
      platform.update(connected)
      assertEquals(connected, values.receive())
    } finally {
      collection.cancelAndJoin()
    }

    assertEquals(1, platform.unregistrationCount.get())
  }

  @Test
  fun snapshotFailureAfterRegistrationStillUnregisters() = runBlocking {
    val failure = IllegalStateException("snapshot failed")
    val platform = FakeConnectivityPlatform(NetworkConnectivityState.DISCONNECTED).apply {
      snapshotFailure = failure
    }
    var observed: Throwable? = null

    try {
      ConnectivityMonitor(platform).states().first()
    } catch (cause: Throwable) {
      observed = cause
    }

    assertSame(failure, observed)
    assertEquals(1, platform.unregistrationCount.get())
  }

  @Test
  fun callbackSnapshotFailureClosesFlowAndUnregisters() = runBlocking {
    val failure = IllegalStateException("callback snapshot failed")
    val platform = FakeConnectivityPlatform(NetworkConnectivityState.DISCONNECTED)
    val collection = async(start = CoroutineStart.UNDISPATCHED) {
      try {
        ConnectivityMonitor(platform).states().collect { }
        null
      } catch (cause: Throwable) {
        cause
      }
    }

    platform.snapshotFailure = failure
    platform.notifyChanged()

    assertSame(failure, collection.await())
    assertEquals(1, platform.unregistrationCount.get())
  }

  private fun connectedWifi(): NetworkConnectivityState =
    NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = true,
      transports = setOf(NetworkTransport.WIFI),
    )

  private class FakeConnectivityPlatform(
    @Volatile private var current: NetworkConnectivityState,
  ) : ConnectivityPlatform {
    val registrationCount = AtomicInteger()
    val unregistrationCount = AtomicInteger()
    @Volatile var notifyDuringRegistration = false
    @Volatile var snapshotFailure: Throwable? = null
    @Volatile private var listener: (() -> Unit)? = null

    override fun snapshot(): NetworkConnectivityState {
      snapshotFailure?.let { throw it }
      return current
    }

    override fun register(onChanged: () -> Unit): ListenerRegistration {
      registrationCount.incrementAndGet()
      listener = onChanged
      if (notifyDuringRegistration) onChanged()
      return ListenerRegistration {
        unregistrationCount.incrementAndGet()
        listener = null
      }
    }

    fun update(state: NetworkConnectivityState) {
      current = state
      listener?.invoke()
    }

    fun notifyChanged() {
      listener?.invoke()
    }
  }
}
