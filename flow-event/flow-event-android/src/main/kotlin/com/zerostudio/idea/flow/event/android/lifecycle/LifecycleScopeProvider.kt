package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.zerostudio.idea.flow.event.android.requireValidMinActiveState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The owner-bound coroutine scope for lifecycle-aware event collection.
 *
 * The returned scope is cancelled when the Lifecycle reaches DESTROYED. It must not be retained
 * beyond the LifecycleOwner's lifetime or used for durable/background work.
 */
public val LifecycleOwner.lifecycleEventScope: CoroutineScope
  get() = lifecycleScope

/**
 * Launches [block] while the owner is at least [minActiveState].
 *
 * Each active interval runs in a child coroutine. The returned handle owns the outer lifecycle
 * observer coroutine; cancelling it stops the current interval and prevents future restarts.
 */
public fun LifecycleOwner.launchWhileAtLeast(
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  block: suspend CoroutineScope.() -> Unit,
): LifecycleSubscription {
  minActiveState.requireValidMinActiveState()
  val job = lifecycleEventScope.launch {
    lifecycle.repeatOnLifecycle(minActiveState, block)
  }
  return LifecycleSubscription(job)
}
