package com.zerostudio.idea.flow.event.android.connectivity

import java.util.Collections

/**
 * An immutable snapshot of the system's default network capabilities.
 *
 * [hasInternetCapability] describes the network's declared capability; [isValidated] describes
 * Android's validation that it can reach the public internet. Neither value guarantees that a
 * particular remote service is reachable.
 */
public class NetworkConnectivityState(
  public val hasNetwork: Boolean,
  public val hasInternetCapability: Boolean,
  public val isValidated: Boolean,
  transports: Set<NetworkTransport>,
  public val isMetered: Boolean = false,
) {
  public val transports: Set<NetworkTransport> =
    Collections.unmodifiableSet(HashSet(transports))

  init {
    require(hasNetwork ||
      (!hasInternetCapability && !isValidated && transports.isEmpty() && !isMetered)
    ) {
      "A missing network cannot expose capabilities or transports"
    }
    require(!isValidated || hasInternetCapability) {
      "A validated network must advertise internet capability"
    }
  }

  override fun equals(other: Any?): Boolean =
    this === other ||
      (other is NetworkConnectivityState &&
        hasNetwork == other.hasNetwork &&
        hasInternetCapability == other.hasInternetCapability &&
        isValidated == other.isValidated &&
        isMetered == other.isMetered &&
        transports == other.transports)

  override fun hashCode(): Int {
    var result = hasNetwork.hashCode()
    result = 31 * result + hasInternetCapability.hashCode()
    result = 31 * result + isValidated.hashCode()
    result = 31 * result + isMetered.hashCode()
    result = 31 * result + transports.hashCode()
    return result
  }

  override fun toString(): String =
    "NetworkConnectivityState(hasNetwork=$hasNetwork, " +
    "hasInternetCapability=$hasInternetCapability, isValidated=$isValidated, " +
    "isMetered=$isMetered, " +
      "transports=$transports)"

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
