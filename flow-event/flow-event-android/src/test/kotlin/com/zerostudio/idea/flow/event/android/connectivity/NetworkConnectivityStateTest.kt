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
}
