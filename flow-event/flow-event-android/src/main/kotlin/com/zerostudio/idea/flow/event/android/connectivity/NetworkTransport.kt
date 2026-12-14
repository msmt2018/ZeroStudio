package com.zerostudio.idea.flow.event.android.connectivity

/** Transport categories exposed without retaining Android Network or Connectivity objects. */
public enum class NetworkTransport {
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
