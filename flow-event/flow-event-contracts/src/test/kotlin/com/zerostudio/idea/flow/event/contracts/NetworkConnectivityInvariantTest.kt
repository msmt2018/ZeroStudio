package com.zerostudio.idea.flow.event.contracts

import com.zerostudio.idea.flow.event.contracts.network.Connectivity
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkTransportType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConnectivityInvariantTest {
  @Test
  fun transportSetIsDefensiveAndUnmodifiable() {
    val source = linkedSetOf(NetworkTransportType.WIFI)
    val event = ConnectivityChanged(
      connectivity = Connectivity.CONNECTED,
      networkType = NetworkTransportType.WIFI,
      transports = source,
    )
    source.add(NetworkTransportType.VPN)
    assertFalse(NetworkTransportType.VPN in event.transports)
    assertTrue(NetworkTransportType.WIFI in event.transports)
    try {
      @Suppress("UNCHECKED_CAST")
      (event.transports as MutableSet<NetworkTransportType>).add(NetworkTransportType.VPN)
      throw AssertionError("transport snapshot must be immutable")
    } catch (_: UnsupportedOperationException) {
      // Expected.
    }
  }

  @Test
  fun disconnectedSnapshotCannotRetainAnyNetworkCapabilities() {
    assertRejected {
      ConnectivityChanged(
        connectivity = Connectivity.DISCONNECTED,
        hasNetwork = false,
        isMetered = true,
      )
    }
    assertRejected {
      ConnectivityChanged(
        connectivity = Connectivity.DISCONNECTED,
        hasNetwork = false,
        transports = setOf(NetworkTransportType.WIFI),
      )
    }
  }

  @Test
  fun validatedNetworkRequiresInternetCapabilityAndOneTransportForNetworkType() {
    assertRejected {
      ConnectivityChanged(
        connectivity = Connectivity.UNAVAILABLE,
        hasNetwork = true,
        hasInternetCapability = false,
        isValidated = true,
      )
    }
    assertRejected {
      ConnectivityChanged(
        connectivity = Connectivity.CONNECTED,
        networkType = NetworkTransportType.WIFI,
        transports = setOf(NetworkTransportType.WIFI, NetworkTransportType.VPN),
      )
    }
    assertRejected {
      ConnectivityChanged(
        connectivity = Connectivity.CONNECTED,
        networkType = NetworkTransportType.WIFI,
        transports = setOf(NetworkTransportType.CELLULAR),
      )
    }
  }

  private inline fun assertRejected(block: () -> Unit) {
    try {
      block()
      throw AssertionError("Expected IllegalArgumentException")
    } catch (_: IllegalArgumentException) {
      // Expected.
    }
  }
}
