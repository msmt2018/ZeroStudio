package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Collects only while the owner is at or above [minActiveState].
 *
 * A stop cancels the active collection; a later start creates a fresh collection. Ephemeral
 * SharedFlow events emitted while stopped are not replayed by this adapter.
 */
public class LifecycleEventCollector(
  private val lifecycleOwner: LifecycleOwner,
  private val minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
) {
  init {
    require(
      minActiveState != Lifecycle.State.INITIALIZED &&
        minActiveState != Lifecycle.State.DESTROYED,
    ) { "Lifecycle collection requires CREATED, STARTED, or RESUMED state" }
  }

  /** Collects [flow] during each active interval. */
  public fun <T> collect(
    flow: Flow<T>,
    collector: suspend (T) -> Unit,
  ): LifecycleSubscription = collect { flow.collect(collector) }

  internal fun collect(block: suspend CoroutineScope.() -> Unit): LifecycleSubscription {
    val collectionJob: Job = lifecycleOwner.lifecycleScope.launch {
      lifecycleOwner.lifecycle.repeatOnLifecycle(minActiveState) {
        block()
      }
    }
    return LifecycleSubscription(collectionJob)
  }
}
