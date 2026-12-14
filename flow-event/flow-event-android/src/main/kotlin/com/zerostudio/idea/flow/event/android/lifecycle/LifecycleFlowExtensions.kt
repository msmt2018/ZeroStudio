package com.zerostudio.idea.flow.event.android.lifecycle

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.flow.Flow

/** Collects a Flow while [lifecycleOwner] is active, cancelling and restarting across stops. */
public fun <T> Flow<T>.collectWithLifecycle(
  lifecycleOwner: LifecycleOwner,
  minActiveState: Lifecycle.State = Lifecycle.State.STARTED,
  collector: suspend (T) -> Unit,
): LifecycleSubscription =
  LifecycleEventCollector(lifecycleOwner, minActiveState).collect(this, collector)
