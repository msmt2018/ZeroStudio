package com.zerostudio.idea.flow.event.android.lifecycle

import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.joinAll

/**
 * Handle for work whose collection is controlled by an Android Lifecycle.
 *
 * Closing is non-blocking and idempotent. Use [cancelAndJoin] when teardown must wait until the
 * active lifecycle block has released its upstream subscription and callback registrations.
 */
public class LifecycleSubscription internal constructor(
  private val job: Job,
) : AutoCloseable {
  public val isActive: Boolean
    get() = job.isActive

  public val isCompleted: Boolean
    get() = job.isCompleted

  public fun cancel() {
    job.cancel()
  }

  public suspend fun join() {
    job.join()
  }

  public suspend fun cancelAndJoin() {
    job.cancelAndJoin()
  }

  override fun close() {
    cancel()
  }
}
