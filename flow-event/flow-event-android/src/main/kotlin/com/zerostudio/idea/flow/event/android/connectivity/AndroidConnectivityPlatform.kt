package com.zerostudio.idea.flow.event.android.connectivity

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.RequiresApi
import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration

/**
 * Reads Android's default-network state and bridges capability changes.
 *
 * The host application must declare `android.permission.ACCESS_NETWORK_STATE`. Default-network
 * callbacks require API 24 or newer; construction fails explicitly on older devices.
 */
@RequiresApi(Build.VERSION_CODES.N)
public class AndroidConnectivityPlatform(
  private val connectivityManager: ConnectivityManager,
) : ConnectivityPlatform {
  init {
    require(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      "Default network monitoring requires Android API 24 or newer"
    }
  }

  override fun snapshot(): NetworkConnectivityState {
    val network: Network = connectivityManager.activeNetwork
      ?: return NetworkConnectivityState.DISCONNECTED
    val capabilities = connectivityManager.getNetworkCapabilities(network)
      ?: return NetworkConnectivityState.DISCONNECTED
    val transports = buildSet {
      if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) {
        add(NetworkTransport.BLUETOOTH)
      }
      if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
        add(NetworkTransport.CELLULAR)
      }
      if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) {
        add(NetworkTransport.ETHERNET)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_LOWPAN)
      ) {
        add(NetworkTransport.LOWPAN)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_USB)
      ) {
        add(NetworkTransport.USB)
      }
      if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
        add(NetworkTransport.VPN)
      }
      if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
        add(NetworkTransport.WIFI)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 &&
        capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI_AWARE)
      ) {
        add(NetworkTransport.WIFI_AWARE)
      }
      if (isEmpty()) add(NetworkTransport.OTHER)
    }
    val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    return NetworkConnectivityState(
      hasNetwork = true,
      hasInternetCapability = hasInternet,
      isValidated = hasInternet &&
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
      transports = transports,
      isMetered = connectivityManager.isActiveNetworkMetered,
    )
  }

  override fun register(onChanged: () -> Unit): ListenerRegistration {
    val callback = object : ConnectivityManager.NetworkCallback() {
      override fun onAvailable(network: Network) = onChanged()

      override fun onLost(network: Network) = onChanged()

      override fun onCapabilitiesChanged(
        network: Network,
        networkCapabilities: NetworkCapabilities,
      ) = onChanged()

      override fun onUnavailable() = onChanged()
    }
    connectivityManager.registerDefaultNetworkCallback(callback)
    return ListenerRegistration.once {
      connectivityManager.unregisterNetworkCallback(callback)
    }
  }
}
