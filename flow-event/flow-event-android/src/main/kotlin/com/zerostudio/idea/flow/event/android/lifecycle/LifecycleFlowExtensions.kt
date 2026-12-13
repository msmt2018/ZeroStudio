package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import kotlinx.coroutines.flow.Flow

/**
 * Returns a flow that collects upstream only while [lifecycle] is at least [minActiveState].
 *
 * The upstream is cancelled below the threshold and recollected when the lifecycle becomes
 * active again. This is a lifecycle gate, not a replay mechanism: emissions produced while stopped
 * are not recovered unless the upstream itself retains state or replay.
 */
public fun <T> Flow<T>.flowWhileAtLeast(
  lifecycle: Lifecycle,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
): Flow<T> {
  require(minActiveState != Lifecycle.State.DESTROYED) {
    "DESTROYED is not a valid minimum active state"
  }
  return flowWithLifecycle(lifecycle, minActiveState)
}
