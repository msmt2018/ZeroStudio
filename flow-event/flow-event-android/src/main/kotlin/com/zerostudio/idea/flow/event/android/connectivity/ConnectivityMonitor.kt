package com.zerostudio.idea.flow.event.android.connectivity

import com.zerostudio.idea.flow.event.android.callback.CallbackRegistrationGuard
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * Provides a cold, conflated stream of current default-network state.
 *
 * Each collector owns one platform listener. Callbacks that race listener registration are
 * reconciled against a fresh snapshot before they can be emitted, and cancellation unregisters
 * the listener. Intermediate connectivity transitions may be conflated; consumers needing an
 * audit log must use a separate durable source.
 */
public class ConnectivityMonitor(
  private val platform: ConnectivityPlatform,
) {
  public fun states(): Flow<NetworkConnectivityState> = callbackFlow {
    val registrationGuard = CallbackRegistrationGuard()
    val lock = Any()
    var initialized = false
    var refreshPending = false

    fun refresh() {
      synchronized(lock) {
        if (!initialized) {
          refreshPending = true
        } else {
          val snapshot = try {
            platform.snapshot()
          } catch (failure: Exception) {
            close(failure)
            return
          }
          trySend(snapshot)
        }
      }
    }

    try {
      registrationGuard.attach(platform.register(::refresh))
      synchronized(lock) {
        trySend(platform.snapshot())
        initialized = true
        if (refreshPending) {
          refreshPending = false
          trySend(platform.snapshot())
        }
      }
      awaitClose { registrationGuard.close() }
    } finally {
      registrationGuard.close()
    }
  }.buffer(Channel.CONFLATED).distinctUntilChanged()
}
