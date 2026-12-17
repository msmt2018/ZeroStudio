package com.zerostudio.idea.flow.event.runtime.monitoring

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Runs one non-overlapping diagnostic sampling loop in a caller-owned scope.
 *
 * The sampler never creates an independent process-lifetime scope. Cancelling the owner scope
 * stops sampling; [close] and [closeAndJoin] provide explicit teardown. Sampling failures are
 * isolated from the owner scope and counted, while cancellation is always propagated.
 */
public class PeriodicEventSampler(
  ownerScope: CoroutineScope,
  intervalMillis: Long,
  initialDelayMillis: Long = 0L,
  private val sample: suspend () -> Unit,
  private val onFailure: (Exception) -> Unit = {},
) : AutoCloseable {
  private val intervalMillis: Long = intervalMillis
  private val initialDelayMillis: Long = initialDelayMillis
  private val job: Job
  private var failureCount: Long = 0L

  init {
    require(intervalMillis > 0L) { "intervalMillis must be positive" }
    require(initialDelayMillis >= 0L) { "initialDelayMillis must be non-negative" }
    job = ownerScope.launch {
      if (initialDelayMillis > 0L) delay(initialDelayMillis)
      while (isActive) {
        try {
          sample()
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Exception) {
          synchronized(this@PeriodicEventSampler) {
            if (failureCount < Long.MAX_VALUE) failureCount++
          }
          try {
            onFailure(failure)
          } catch (_: Exception) {
            // Diagnostics failure reporting must not terminate the owner scope.
          }
        }
        delay(this@PeriodicEventSampler.intervalMillis)
      }
    }
  }

  /** Number of failed sampling attempts; saturates instead of wrapping. */
  public val failedSampleCount: Long
    get() = synchronized(this) { failureCount }

  public val isActive: Boolean
    get() = job.isActive

  override fun close() {
    job.cancel()
  }

  /** Cancels sampling and waits until an in-flight sample has unwound. */
  public suspend fun closeAndJoin() {
    job.cancelAndJoin()
  }
}
