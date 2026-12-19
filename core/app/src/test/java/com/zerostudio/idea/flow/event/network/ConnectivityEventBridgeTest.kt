package com.zerostudio.idea.flow.event.network

import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration
import com.zerostudio.idea.flow.event.android.connectivity.ConnectivityMonitor
import com.zerostudio.idea.flow.event.android.connectivity.ConnectivityPlatform
import com.zerostudio.idea.flow.event.android.connectivity.NetworkConnectivityState
import com.zerostudio.idea.flow.event.android.connectivity.NetworkTransport
import com.zerostudio.idea.flow.event.contracts.network.Connectivity
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkEvent
import com.zerostudio.idea.flow.event.contracts.network.NetworkTopics
import com.zerostudio.idea.flow.event.contracts.network.NetworkTransportType
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ConnectivityEventBridgeTest {
  @Test
  fun publishesConnectivitySnapshotsAndUnregistersPlatformListenerOnCancellation() = runBlocking {
    val platform =
      MutableConnectivityPlatform(
        NetworkConnectivityState(
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = true,
          transports = setOf(NetworkTransport.WIFI),
        )
      )
    platform.failNextSnapshot(IllegalStateException("temporary snapshot failure"))
    val bus = InMemoryEventBus()
    val parentScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val runtime =
      ApplicationEventRuntime(
        bus = bus,
        parentScope = parentScope,
        shutdownBus = { bus.close() },
        releaseScope = { scopeId -> bus.releaseScope(scopeId) },
      )
    val domain = runtime.applicationDomain()
    val bridge =
      ConnectivityEventBridge(
        runtime = runtime,
        connectivityMonitor = ConnectivityMonitor(platform),
      )
    val received = Channel<NetworkEvent>(Channel.UNLIMITED)
    val subscribed = CompletableDeferred<Unit>()
    val subscription =
      domain.subscribe(
        topic = NetworkTopics.events,
        options = SubscriptionOptions<NetworkEvent>(start = CoroutineStart.UNDISPATCHED),
      ) { envelope ->
        subscribed.complete(Unit)
        received.send(envelope.payload)
      }

    assertNull(bridge.states.value)
    val bridgeJob = launch { bridge.run() }
    try {
      withTimeout(TEST_TIMEOUT_MILLIS) { subscribed.await() }
      val connected =
        ConnectivityChanged(
          connectivity = Connectivity.CONNECTED,
          networkType = NetworkTransportType.WIFI,
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = true,
          transports = setOf(NetworkTransportType.WIFI),
        )
      assertEquals(connected, withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() })
      assertEquals(
        connected,
        withTimeout(TEST_TIMEOUT_MILLIS) { bridge.states.first { it == connected } },
      )
      assertEquals(2, platform.registerCount.get())

      platform.update(NetworkConnectivityState.DISCONNECTED)
      val disconnected =
        ConnectivityChanged(
          connectivity = Connectivity.DISCONNECTED,
          hasNetwork = false,
        )
      assertEquals(disconnected, withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() })
      assertEquals(
        disconnected,
        withTimeout(TEST_TIMEOUT_MILLIS) { bridge.states.first { it == disconnected } },
      )

      platform.update(
        NetworkConnectivityState(
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = false,
          transports = setOf(NetworkTransport.CELLULAR),
          isMetered = true,
        )
      )
      val unvalidated =
        ConnectivityChanged(
          connectivity = Connectivity.UNAVAILABLE,
          networkType = NetworkTransportType.CELLULAR,
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = false,
          isMetered = true,
          transports = setOf(NetworkTransportType.CELLULAR),
        )
      assertEquals(unvalidated, withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() })
      assertEquals(
        unvalidated,
        withTimeout(TEST_TIMEOUT_MILLIS) { bridge.states.first { it == unvalidated } },
      )
    } finally {
      bridgeJob.cancelAndJoin()
      subscription.cancelAndJoin()
      runtime.close()
      parentScope.cancel()
      received.close()
    }

    assertEquals(2, platform.unregisterCount.get())
  }

  private class MutableConnectivityPlatform(
    @Volatile private var current: NetworkConnectivityState,
  ) : ConnectivityPlatform {
    private var callback: (() -> Unit)? = null
    private val nextSnapshotFailure = AtomicReference<RuntimeException?>()
    val registerCount = AtomicInteger()
    val unregisterCount = AtomicInteger()

    override fun snapshot(): NetworkConnectivityState {
      nextSnapshotFailure.getAndSet(null)?.let { throw it }
      return current
    }

    fun failNextSnapshot(failure: RuntimeException) {
      nextSnapshotFailure.set(failure)
    }

    override fun register(onChanged: () -> Unit): ListenerRegistration {
      registerCount.incrementAndGet()
      callback = onChanged
      return ListenerRegistration {
        callback = null
        unregisterCount.incrementAndGet()
      }
    }

    fun update(state: NetworkConnectivityState) {
      current = state
      callback?.invoke()
    }
  }

  private companion object {
    const val TEST_TIMEOUT_MILLIS = 5_000L
  }
}
