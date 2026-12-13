package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

/**
 * Collects [Flow] only during active lifecycle intervals.
 *
 * Collection is sequential within each interval. When the lifecycle falls below the threshold,
 * the current upstream collection is cancelled and fully joined before a later interval starts.
 */
public suspend fun <T> Flow<T>.collectWhileAtLeast(
  lifecycle: Lifecycle,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  collector: suspend (T) -> Unit,
) {
  require(minActiveState != Lifecycle.State.DESTROYED) {
    "DESTROYED is not a valid minimum active state"
  }
  lifecycle.repeatOnLifecycle(minActiveState) {
    this@collectWhileAtLeast.collect(collector)
  }
}
