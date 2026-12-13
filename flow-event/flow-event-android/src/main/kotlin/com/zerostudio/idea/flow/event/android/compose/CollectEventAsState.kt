package com.zerostudio.idea.flow.event.android.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.Flow

/**
 * Collects the latest Flow value as Compose state while the lifecycle is active.
 *
 * The upstream collection stops below [minActiveState]. The last collected value remains in
 * Compose state; this helper does not buffer or replay values emitted while inactive.
 */
@Composable
public fun <T : Any> Flow<T>.collectEventAsState(
  initialValue: T,
  lifecycleOwner: LifecycleOwner = LocalLifecycleOwner.current,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
): State<T> = collectAsStateWithLifecycle(
  initialValue = initialValue,
  lifecycle = lifecycleOwner.lifecycle,
  minActiveState = minActiveState,
)
