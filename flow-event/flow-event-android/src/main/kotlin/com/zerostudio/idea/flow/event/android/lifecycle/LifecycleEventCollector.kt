package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.zerostudio.idea.flow.event.android.requireValidMinActiveState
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
  minActiveState.requireValidMinActiveState()
  lifecycle.repeatOnLifecycle(minActiveState) {
    this@collectWhileAtLeast.collect(collector)
  }
}
