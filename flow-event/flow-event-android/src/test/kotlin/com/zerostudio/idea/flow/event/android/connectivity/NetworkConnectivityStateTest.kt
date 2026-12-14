package com.zerostudio.idea.flow.event.android.connectivity

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkConnectivityStateTest {
  @Test
  fun disconnectedStateHasNoNetworkCapabilities() {
    assertFalse(NetworkConnectivityState.DISCONNECTED.hasNetwork)
    assertFalse(NetworkConnectivityState.DISCONNECTED.hasInternetCapability)
    assertFalse(NetworkConnectivityState.DISCONNECTED.isValidated)
    assertFalse(NetworkConnectivityState.DISCONNECTED.isMetered)
    assertTrue(NetworkConnectivityState.DISCONNECTED.transports.isEmpty())
  }

  @Test
  fun acceptsUnvalidatedNetworkWithoutClaimingInternetReachability() {
    val state = NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = false,
      transports = setOf(NetworkTransport.CELLULAR, NetworkTransport.VPN),
    )

    assertTrue(state.hasNetwork)
    assertEquals(setOf(NetworkTransport.CELLULAR, NetworkTransport.VPN), state.transports)
  }

  @Test
  fun preservesMeteredStateForCurrentNetwork() {
    val state = NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = true,
      transports = setOf(NetworkTransport.CELLULAR),
      isMetered = true,
    )

    assertTrue(state.isMetered)
  }

  @Test
  fun defensivelyCopiesAndProtectsTransportSet() {
    val transports = mutableSetOf(NetworkTransport.WIFI)
    val state = NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = true,
      transports = transports,
      isMetered = true,
    )
    transports += NetworkTransport.VPN

    assertEquals(setOf(NetworkTransport.WIFI), state.transports)
    val equivalent = NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = true,
      isValidated = true,
      transports = setOf(NetworkTransport.WIFI),
      isMetered = true,
    )
    assertEquals(state, equivalent)
    assertEquals(state.hashCode(), equivalent.hashCode())
    val immutableTransports = state.transports as MutableSet<NetworkTransport>
    try {
      immutableTransports += NetworkTransport.CELLULAR
      error("Expected the transport set to be immutable")
    } catch (_: UnsupportedOperationException) {
      assertEquals(setOf(NetworkTransport.WIFI), state.transports)
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsCapabilitiesForMissingNetwork() {
    NetworkConnectivityState(
      hasNetwork = false,
      hasInternetCapability = true,
      isValidated = false,
      transports = emptySet(),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsValidatedNetworkWithoutInternetCapability() {
    NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = false,
      isValidated = true,
      transports = emptySet(),
    )
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsMeteredStateWithoutNetwork() {
    NetworkConnectivityState(
      hasNetwork = false,
      hasInternetCapability = false,
      isValidated = false,
      transports = emptySet(),
      isMetered = true,
    )
  }
}
