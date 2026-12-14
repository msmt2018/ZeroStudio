package com.zerostudio.idea.flow.event.android.connectivity

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration
import com.zerostudio.idea.flow.event.android.lifecycle.LifecycleEventCollector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class ConnectivityLifecycleTest {
  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun lifecycleStopAndRestartReleasesAndRecreatesPlatformRegistration() = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val owner = TestLifecycleOwner()
    owner.registry.currentState = Lifecycle.State.CREATED
    val platform = FakeConnectivityPlatform()
    val received = mutableListOf<NetworkConnectivityState>()
    val subscription =
      LifecycleEventCollector(owner).collect(ConnectivityMonitor(platform).states()) { state ->
        received += state
      }

    try {
      runCurrent()
      assertEquals(0, platform.registrationCount.get())

      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertEquals(1, platform.registrationCount.get())
      assertTrue(subscription.isActive)
      assertEquals(listOf(NetworkConnectivityState.DISCONNECTED), received)

      val connected = connectedWifi()
      platform.update(connected)
      runCurrent()
      assertEquals(listOf(NetworkConnectivityState.DISCONNECTED, connected), received)

      owner.registry.currentState = Lifecycle.State.CREATED
      runCurrent()
      assertEquals(1, platform.unregistrationCount.get())
      assertFalse(subscription.isActive)

      platform.update(NetworkConnectivityState.DISCONNECTED)
      owner.registry.currentState = Lifecycle.State.STARTED
      runCurrent()
      assertEquals(2, platform.registrationCount.get())
      assertTrue(subscription.isActive)
      assertEquals(
        listOf(
          NetworkConnectivityState.DISCONNECTED,
          connected,
          NetworkConnectivityState.DISCONNECTED,
        ),
        received,
      )

      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      assertEquals(2, platform.unregistrationCount.get())
      assertTrue(subscription.isCompleted)
    } finally {
      owner.registry.currentState = Lifecycle.State.DESTROYED
      runCurrent()
      subscription.cancelAndJoin()
      Dispatchers.resetMain()
    }
  }

  private class TestLifecycleOwner : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)

    override val lifecycle: Lifecycle
      get() = registry
  }

  private class FakeConnectivityPlatform : ConnectivityPlatform {
    val registrationCount = AtomicInteger()
    val unregistrationCount = AtomicInteger()
    private var current = NetworkConnectivityState.DISCONNECTED
    private var listener: (() -> Unit)? = null

    override fun snapshot(): NetworkConnectivityState = current

    override fun register(onChanged: () -> Unit): ListenerRegistration {
      registrationCount.incrementAndGet()
      listener = onChanged
      return ListenerRegistration {
        unregistrationCount.incrementAndGet()
        listener = null
      }
    }

    fun update(state: NetworkConnectivityState) {
      current = state
      listener?.invoke()
    }
  }

  private fun connectedWifi(): NetworkConnectivityState =
    NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = true,
      transports = setOf(NetworkTransport.WIFI),
    )
}
