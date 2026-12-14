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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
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

    val bridgeJob = launch { bridge.run() }
    try {
      withTimeout(TEST_TIMEOUT_MILLIS) { subscribed.await() }
      assertEquals(
        ConnectivityChanged(
          connectivity = Connectivity.CONNECTED,
          networkType = "WIFI",
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = true,
          transports = setOf(NetworkTransportType.WIFI),
        ),
        withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() },
      )

      platform.update(NetworkConnectivityState.DISCONNECTED)
      assertEquals(
        ConnectivityChanged(
          connectivity = Connectivity.DISCONNECTED,
          hasNetwork = false,
        ),
        withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() },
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
      assertEquals(
        ConnectivityChanged(
          connectivity = Connectivity.UNAVAILABLE,
          networkType = "CELLULAR",
          hasNetwork = true,
          hasInternetCapability = true,
          isValidated = false,
          isMetered = true,
          transports = setOf(NetworkTransportType.CELLULAR),
        ),
        withTimeout(TEST_TIMEOUT_MILLIS) { received.receive() },
      )
    } finally {
      bridgeJob.cancelAndJoin()
      subscription.cancelAndJoin()
      runtime.close()
      parentScope.cancel()
      received.close()
    }

    assertEquals(1, platform.unregisterCount.get())
  }

  private class MutableConnectivityPlatform(
    @Volatile private var current: NetworkConnectivityState,
  ) : ConnectivityPlatform {
    private var callback: (() -> Unit)? = null
    val unregisterCount = AtomicInteger()

    override fun snapshot(): NetworkConnectivityState = current

    override fun register(onChanged: () -> Unit): ListenerRegistration {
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
    const val TEST_TIMEOUT_MILLIS = 2_000L
  }
}
