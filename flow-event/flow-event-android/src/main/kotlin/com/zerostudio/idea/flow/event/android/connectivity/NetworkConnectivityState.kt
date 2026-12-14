package com.zerostudio.idea.flow.event.android.connectivity

/**
 * An immutable snapshot of the system's default network capabilities.
 *
 * [hasInternetCapability] describes the network's declared capability; [isValidated] describes
 * Android's validation that it can reach the public internet. Neither value guarantees that a
 * particular remote service is reachable.
 */
public data class NetworkConnectivityState(
  public val hasNetwork: Boolean,
  public val hasInternetCapability: Boolean,
  public val isValidated: Boolean,
  public val transports: Set<NetworkTransport>,
) {
  init {
    require(hasNetwork || (!hasInternetCapability && !isValidated && transports.isEmpty())) {
      "A missing network cannot expose capabilities or transports"
    }
    require(!isValidated || hasInternetCapability) {
      "A validated network must advertise internet capability"
    }
  }

  public companion object {
    public val DISCONNECTED: NetworkConnectivityState =
      NetworkConnectivityState(
        hasNetwork = false,
        hasInternetCapability = false,
        isValidated = false,
        transports = emptySet(),
      )
  }
}
