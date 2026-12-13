package com.zerostudio.idea.flow.event.android.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.LifecycleOwner
import com.zerostudio.idea.flow.event.android.requireValidMinActiveState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect

/**
 * Collects a Flow in a composition while its lifecycle is active.
 *
 * The callback is updated without restarting collection. Leaving composition cancels the effect;
 * falling below [minActiveState] cancels the active upstream collection until the lifecycle
 * becomes active again.
 */
@Composable
public fun <T> Flow<T>.CollectEventWithLifecycle(
  lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  onEvent: (T) -> Unit,
) {
  minActiveState.requireValidMinActiveState()
  val currentOnEvent = rememberUpdatedState(onEvent)
  LaunchedEffect(this, lifecycleOwner, minActiveState) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(minActiveState) {
      this@CollectEventWithLifecycle.collect { value ->
        currentOnEvent.value(value)
      }
    }
  }
}
