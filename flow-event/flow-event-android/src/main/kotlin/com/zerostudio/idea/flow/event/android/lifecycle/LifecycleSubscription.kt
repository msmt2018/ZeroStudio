package com.zerostudio.idea.flow.event.android.lifecycle

import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean

/** Lifecycle-owned facade for a Core subscription or Flow collection. */
public class LifecycleSubscription internal constructor(
  job: Job,
  private val activeCollection: AtomicBoolean,
) : SubscriptionHandle by SubscriptionHandle.from(job) {
  override val isActive: Boolean
    get() = activeCollection.get()
}
