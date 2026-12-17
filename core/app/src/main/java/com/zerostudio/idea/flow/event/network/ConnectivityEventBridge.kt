package com.zerostudio.idea.flow.event.network

import com.zerostudio.idea.flow.event.android.connectivity.ConnectivityMonitor
import com.zerostudio.idea.flow.event.android.connectivity.NetworkConnectivityState
import com.zerostudio.idea.flow.event.android.connectivity.NetworkTransport
import com.zerostudio.idea.flow.event.contracts.network.Connectivity
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkEvent
import com.zerostudio.idea.flow.event.contracts.network.NetworkTopics
import com.zerostudio.idea.flow.event.contracts.network.NetworkTransportType
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Application adapter from ConnectivityMonitor snapshots to NetworkTopics.
 * The exposed StateFlow is a latest-state projection, not an event history or replay store.
 */
@Singleton
class ConnectivityEventBridge @Inject constructor(
  private val runtime: ApplicationEventRuntime,
  private val connectivityMonitor: ConnectivityMonitor,
) {
  private val lifecycleLock = Any()
  private var running = false
  private val mutableStates = MutableStateFlow<ConnectivityChanged?>(null)

  /** Latest connectivity snapshot for state-oriented consumers; null until the first callback. */
  public val states: StateFlow<ConnectivityChanged?> = mutableStates.asStateFlow()

  internal suspend fun run(onStarted: () -> Unit = {}) {
    synchronized(lifecycleLock) {
      check(!running) { "Connectivity event bridge is already running" }
      running = true
    }

    var subscription: SubscriptionHandle? = null
    try {
      val domain = runtime.applicationDomain()
      subscription =
        domain.subscribe(
          topic = NetworkTopics.events,
          options = SubscriptionOptions<NetworkEvent>(start = CoroutineStart.UNDISPATCHED),
        ) { envelope ->
          val event = envelope.payload
          if (event is ConnectivityChanged) {
            mutableStates.value = event
          }
        }
      var startupSignalled = false
      connectivityMonitor
        .states()
        .retryWhen { failure, attempt ->
          if (failure is CancellationException) {
            throw failure
          }
          logger.error("Connectivity monitor failed; retrying", failure)
          delay(retryDelayMillis(attempt))
          true
        }
        .collect { state ->
          if (!startupSignalled) {
            startupSignalled = true
            onStarted()
          }
          val event = state.toEvent()
          val result =
            domain.publish(
              topic = NetworkTopics.events,
              event = event,
              metadata =
                EventMetadata(
                  source = SOURCE,
                  scopeId = ScopeId(domain.scope.id.value),
                  schemaVersion = NetworkTopics.events.schemaVersion,
                ),
            )
          if (result !is ScopedDeliveryResult.Accepted) {
            logger.warn("Connectivity event was not fully delivered: {}", result)
          }
        }
    } finally {
      try {
        subscription?.let { handle ->
          withContext(NonCancellable) { handle.cancelAndJoin() }
        }
      } finally {
        synchronized(lifecycleLock) { running = false }
      }
    }
  }

  private fun NetworkConnectivityState.toEvent(): ConnectivityChanged {
    val eventConnectivity =
      when {
        !hasNetwork -> Connectivity.DISCONNECTED
        isValidated -> Connectivity.CONNECTED
        else -> Connectivity.UNAVAILABLE
      }
    val eventTransports = transports.mapTo(linkedSetOf()) { it.toContractType() }
    return ConnectivityChanged(
      connectivity = eventConnectivity,
      networkType = eventTransports.singleOrNull()?.name,
      hasNetwork = hasNetwork,
      hasInternetCapability = hasInternetCapability,
      isValidated = isValidated,
      isMetered = isMetered,
      transports = eventTransports,
    )
  }

  private fun NetworkTransport.toContractType(): NetworkTransportType =
    when (this) {
      NetworkTransport.BLUETOOTH -> NetworkTransportType.BLUETOOTH
      NetworkTransport.CELLULAR -> NetworkTransportType.CELLULAR
      NetworkTransport.ETHERNET -> NetworkTransportType.ETHERNET
      NetworkTransport.LOWPAN -> NetworkTransportType.LOWPAN
      NetworkTransport.USB -> NetworkTransportType.USB
      NetworkTransport.VPN -> NetworkTransportType.VPN
      NetworkTransport.WIFI -> NetworkTransportType.WIFI
      NetworkTransport.WIFI_AWARE -> NetworkTransportType.WIFI_AWARE
      NetworkTransport.OTHER -> NetworkTransportType.OTHER
    }

  private fun retryDelayMillis(attempt: Long): Long {
    val exponent = attempt.coerceAtMost(MAX_RETRY_EXPONENT).toInt()
    return (RETRY_BASE_DELAY_MILLIS * (1L shl exponent)).coerceAtMost(RETRY_MAX_DELAY_MILLIS)
  }

  private companion object {
    const val SOURCE = "android-connectivity-monitor"
    const val RETRY_BASE_DELAY_MILLIS = 1_000L
    const val RETRY_MAX_DELAY_MILLIS = 30_000L
    const val MAX_RETRY_EXPONENT = 5L
    val logger = LoggerFactory.getLogger(ConnectivityEventBridge::class.java)
  }
}
