package com.zerostudio.idea.flow.event.android.connectivity

import com.zerostudio.idea.flow.event.android.callback.ListenerRegistration

/** Narrow platform boundary used by [ConnectivityMonitor] and deterministic tests. */
public interface ConnectivityPlatform {
  /** Returns the current default-network snapshot, or [NetworkConnectivityState.DISCONNECTED]. */
  public fun snapshot(): NetworkConnectivityState

  /**
   * Registers a callback for changes that may affect [snapshot].
   *
   * Implementations must roll back a partial registration before throwing and return a handle
   * that unregisters the listener exactly once when closed.
   */
  public fun register(onChanged: () -> Unit): ListenerRegistration
}
