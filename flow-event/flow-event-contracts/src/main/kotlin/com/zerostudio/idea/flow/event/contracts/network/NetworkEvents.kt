package com.zerostudio.idea.flow.event.contracts.network

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.TransferId
import java.util.Collections
import java.util.EnumSet

/**
 * Finite classification values used by domain event payloads in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class Connectivity { CONNECTED, DISCONNECTED, UNAVAILABLE }

/**
 * Finite classification values used by domain event payloads in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class NetworkTransportType {
  BLUETOOTH,
  CELLULAR,
  ETHERNET,
  LOWPAN,
  USB,
  VPN,
  WIFI,
  WIFI_AWARE,
  OTHER,
}

/**
 * A default-network snapshot. CONNECTED means Android validated Internet access; UNAVAILABLE
 * means a network exists but it is not validated. [transports] is authoritative when multiple
 * transports apply; [networkType] is populated only for a single transport.
 */
/**
 * Network-domain ConnectivityChanged metadata. The connectivity monitor, request executor, transfer owner,
 * or socket owner publishes the corresponding observed state/outcome; URLs, headers, credentials
 * and message bodies are not carried by this contract. Runtime adapters assign the routing scope.
 */
public class ConnectivityChanged(
  public val connectivity: Connectivity,
  /** Bounded platform network classification label; no URL or request payload is included.
   */
  public val networkType: String? = null,
  public val hasNetwork: Boolean = connectivity != Connectivity.DISCONNECTED,
  public val hasInternetCapability: Boolean = connectivity == Connectivity.CONNECTED,
  public val isValidated: Boolean = connectivity == Connectivity.CONNECTED,
  public val isMetered: Boolean = false,
  /** All applicable transports; may contain multiple simultaneous transport types. */
  transports: Set<NetworkTransportType> = emptySet(),
 ) : NetworkEvent {
  /**
   * Defensive immutable snapshot of the transports supplied at construction.
   *
   * The input set is copied into an EnumSet and wrapped against Java/Kotlin mutation. This keeps
   * an event's equality, hash code and published meaning stable after it crosses module boundaries.
   */
  public val transports: Set<NetworkTransportType> =
    Collections.unmodifiableSet(
      EnumSet.noneOf(NetworkTransportType::class.java).apply { addAll(transports) },
    )

  public operator fun component1(): Connectivity = connectivity
  public operator fun component2(): String? = networkType
  public operator fun component3(): Boolean = hasNetwork
  public operator fun component4(): Boolean = hasInternetCapability
  public operator fun component5(): Boolean = isValidated
  public operator fun component6(): Boolean = isMetered
  public operator fun component7(): Set<NetworkTransportType> = transports

  public fun copy(
    connectivity: Connectivity = this.connectivity,
    networkType: String? = this.networkType,
    hasNetwork: Boolean = this.hasNetwork,
    hasInternetCapability: Boolean = this.hasInternetCapability,
    isValidated: Boolean = this.isValidated,
    isMetered: Boolean = this.isMetered,
    transports: Set<NetworkTransportType> = this.transports,
  ): ConnectivityChanged = ConnectivityChanged(
    connectivity = connectivity,
    networkType = networkType,
    hasNetwork = hasNetwork,
    hasInternetCapability = hasInternetCapability,
    isValidated = isValidated,
    isMetered = isMetered,
    transports = transports,
  )

  override fun equals(other: Any?): Boolean =
    this === other || (other is ConnectivityChanged &&
      connectivity == other.connectivity &&
      networkType == other.networkType &&
      hasNetwork == other.hasNetwork &&
      hasInternetCapability == other.hasInternetCapability &&
      isValidated == other.isValidated &&
      isMetered == other.isMetered &&
      transports == other.transports)

  override fun hashCode(): Int {
    var result = connectivity.hashCode()
    result = 31 * result + (networkType?.hashCode() ?: 0)
    result = 31 * result + hasNetwork.hashCode()
    result = 31 * result + hasInternetCapability.hashCode()
    result = 31 * result + isValidated.hashCode()
    result = 31 * result + isMetered.hashCode()
    result = 31 * result + transports.hashCode()
    return result
  }

  override fun toString(): String =
    "ConnectivityChanged(connectivity=$connectivity, networkType=$networkType, " +
      "hasNetwork=$hasNetwork, hasInternetCapability=$hasInternetCapability, " +
      "isValidated=$isValidated, isMetered=$isMetered, transports=$transports)"

  init {
    require(networkType == null || (networkType.isNotBlank() && networkType.length <= 256 &&
      networkType.none(Character::isISOControl))) {
      "networkType must be non-blank and at most 256 characters when provided"
    }
    require(networkType == null || transports.size == 1) {
      "networkType may be populated only when exactly one transport is reported"
    }
    require(hasNetwork || (!hasInternetCapability && !isValidated && !isMetered && transports.isEmpty())) {
      "A disconnected network cannot advertise capabilities, metering, or transports"
    }
    require(!isValidated || hasInternetCapability) {
      "A validated network must advertise internet capability"
    }
    val expectedConnectivity =
      when {
        !hasNetwork -> Connectivity.DISCONNECTED
        isValidated -> Connectivity.CONNECTED
        else -> Connectivity.UNAVAILABLE
      }
    require(connectivity == expectedConnectivity) {
      "Connectivity must agree with the network snapshot"
    }
  }
}

/**
 * Finite classification values used by domain event payloads in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class HttpMethod { GET, POST, PUT, PATCH, DELETE, OTHER }

/**
 * Network-domain HttpRequestStarted metadata. The connectivity monitor, request executor, transfer owner,
 * or socket owner publishes the corresponding observed state/outcome; URLs, headers, credentials
 * and message bodies are not carried by this contract. Runtime adapters assign the routing scope.
 */
public data class HttpRequestStarted(
  public val requestId: RequestId,
  public val serviceId: ResourceId,
  public val method: HttpMethod,
) : NetworkEvent

/**
 * Terminal outcomes reported by the owning operation in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class RequestOutcome { COMPLETED, FAILED, CANCELLED }

/**
 * Network-domain HttpRequestFinished metadata. The connectivity monitor, request executor, transfer owner,
 * or socket owner publishes the corresponding observed state/outcome; URLs, headers, credentials
 * and message bodies are not carried by this contract. Runtime adapters assign the routing scope.
 */
public data class HttpRequestFinished(
  public val requestId: RequestId,
  public val outcome: RequestOutcome,
  /** HTTP response status when one was received; absent when the request ended before a response.
   */
  public val statusCode: Int? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(statusCode == null || statusCode in 100..599) { "statusCode must be an HTTP status" }
    require(outcome == RequestOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed requests"
    }
  }
}

/**
 * Finite classification values used by domain event payloads in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class TransferDirection { DOWNLOAD, UPLOAD }
/**
 * Reported lifecycle or progress states in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class TransferStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * Network-domain TransferLifecycleChanged metadata. The connectivity monitor, request executor, transfer owner,
 * or socket owner publishes the corresponding observed state/outcome; URLs, headers, credentials
 * and message bodies are not carried by this contract. Runtime adapters assign the routing scope.
 */
public data class TransferLifecycleChanged(
  public val transferId: TransferId,
  public val direction: TransferDirection,
  public val status: TransferStatus,
  /** Aggregate transfer counters only; transferred bytes and content are not embedded.
   */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(status == TransferStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for transfer progress"
    }
    require(status == TransferStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed transfers"
    }
  }
}

/**
 * Reported lifecycle or progress states in the Network domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class WebSocketStatus { CONNECTED, DISCONNECTED, MESSAGE_AVAILABLE, FAILED }

/**
 * Network-domain WebSocketChanged metadata. The connectivity monitor, request executor, transfer owner,
 * or socket owner publishes the corresponding observed state/outcome; URLs, headers, credentials
 * and message bodies are not carried by this contract. Runtime adapters assign the routing scope.
 */
public data class WebSocketChanged(
  public val connectionId: ResourceId,
  public val status: WebSocketStatus,
  /** Opaque reference to a bounded WebSocket message; message content remains external.
   */
  public val message: ResourceId? = null,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require(status == WebSocketStatus.MESSAGE_AVAILABLE == (message != null)) {
      "A message reference is required only when a message becomes available"
    }
    require(status == WebSocketStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed WebSocket connections"
    }
  }
}

/** Retry scheduling state; it does not carry request URLs or retry payloads. */
public data class RetryLifecycleChanged(
  public val requestId: RequestId,
  public val attempt: Int,
  public val maxAttempts: Int,
  public val scheduled: Boolean,
) : NetworkEvent {
  init {
    require(attempt > 0) { "attempt must be positive" }
    require(maxAttempts > 0 && attempt <= maxAttempts) {
      "attempt must be within the configured retry limit"
    }
  }
}

/** Authentication state for an opaque service identity. */
public enum class NetworkAuthOutcome { AUTHENTICATED, UNAUTHENTICATED, TOKEN_EXPIRED }

/** Authentication outcome only; credentials and tokens are never represented. */
public data class NetworkAuthStateChanged(
  public val serviceId: ResourceId,
  public val outcome: NetworkAuthOutcome,
  public val failureCode: FailureCode? = null,
) : NetworkEvent {
  init {
    require((outcome == NetworkAuthOutcome.UNAUTHENTICATED ||
      outcome == NetworkAuthOutcome.TOKEN_EXPIRED) == (failureCode != null)) {
      "A failure code is required for unauthenticated or expired authentication state"
    }
  }
}
