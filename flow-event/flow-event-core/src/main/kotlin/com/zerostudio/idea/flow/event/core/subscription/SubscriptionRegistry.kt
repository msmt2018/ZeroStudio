package com.zerostudio.idea.flow.event.core.subscription

import kotlinx.coroutines.Job
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns subscription jobs as a closeable group. Registration and close are linearized.
 * The registry cancels only jobs registered with it, never their caller-owned parent scope.
 */
public class SubscriptionRegistry : AutoCloseable {
  private val lock = Any()
  private val jobs = LinkedHashMap<Long, Job>()
  private var closed = false
  private var nextId = 0L

  public val activeCount: Int
    get() = synchronized(lock) { jobs.size }

  internal fun register(job: Job): SubscriptionHandle {
    val id = synchronized(lock) {
      if (closed) {
        null
      } else {
        check(nextId != Long.MAX_VALUE) { "Subscription registry ID space exhausted" }
        nextId++.also { jobs[it] = job }
      }
    }

    if (id == null) {
      job.cancel()
      throw IllegalStateException("Subscription registry is closed")
    }

    val released = AtomicBoolean(false)
    fun release(cancel: Boolean) {
      if (!released.compareAndSet(false, true)) return
      synchronized(lock) { jobs.remove(id) }
      if (cancel) job.cancel()
    }

    job.invokeOnCompletion { release(cancel = false) }
    return JobSubscriptionHandle(job) { release(cancel = true) }
  }

  /** Cancels all current subscriptions but permits subsequent registrations. */
  public fun cancelAll() {
    val snapshot = synchronized(lock) { jobs.values.toList().also { jobs.clear() } }
    snapshot.forEach { it.cancel() }
  }

  /** Permanently closes this registry. Repeated calls are safe. */
  override fun close() {
    val snapshot = synchronized(lock) {
      if (closed) return
      closed = true
      jobs.values.toList().also { jobs.clear() }
    }
    snapshot.forEach { it.cancel() }
  }

  public val isClosed: Boolean
    get() = synchronized(lock) { closed }
}
