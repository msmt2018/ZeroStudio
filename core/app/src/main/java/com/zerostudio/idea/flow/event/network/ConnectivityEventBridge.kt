package com.zerostudio.idea.flow.event.network

import com.zerostudio.idea.flow.event.android.connectivity.ConnectivityMonitor
import com.zerostudio.idea.flow.event.android.connectivity.NetworkConnectivityState
import com.zerostudio.idea.flow.event.android.connectivity.NetworkTransport
import com.zerostudio.idea.flow.event.contracts.network.Connectivity
import com.zerostudio.idea.flow.event.contracts.network.ConnectivityChanged
import com.zerostudio.idea.flow.event.contracts.network.NetworkTopics
import com.zerostudio.idea.flow.event.contracts.network.NetworkTransportType
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.runtime.ApplicationEventRuntime
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import org.slf4j.LoggerFactory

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

  internal suspend fun run() {
    synchronized(lifecycleLock) {
      check(!running) { "Connectivity event bridge is already running" }
      running = true
    }

    try {
      val domain = runtime.applicationDomain()
      connectivityMonitor.states().collect { state ->
        val event = state.toEvent()
        mutableStates.value = event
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
      synchronized(lifecycleLock) { running = false }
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

  private companion object {
    const val SOURCE = "android-connectivity-monitor"
    val logger = LoggerFactory.getLogger(ConnectivityEventBridge::class.java)
  }
}
