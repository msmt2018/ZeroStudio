package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/**
 * A process-local, hot state holder backed by [MutableStateFlow].
 *
 * State is conflated by equality: collectors observe the latest value and are not guaranteed to
 * receive every intermediate update. Use [ChannelEventStream] or [SharedEventStream] when each
 * individual item must be delivered. The stream never completes; collection lifetime belongs to
 * the caller's coroutine scope.
 *
 * Update lambdas may be evaluated more than once under contention and therefore must be
 * side-effect-free. All mutation operations are thread-safe and linearizable according to the
 * underlying StateFlow contract.
 */
public class StateEventStream<T>(
  initialValue: T,
) {
  private val mutable: MutableStateFlow<T> = MutableStateFlow(initialValue)

  /** Read-only hot state flow. */
  public val flow: StateFlow<T> = mutable.asStateFlow()

  /** Read-only collection boundary typed as Flow when consumers should not depend on StateFlow. */
  @OptIn(ExperimentalCoroutinesApi::class)
  public fun asFlow(): Flow<T> = flow.asFlow()

  /** Compatibility alias for APIs that describe the exposed StateFlow as state. */
  public val state: StateFlow<T>
    get() = flow

  /** Latest state snapshot. */
  public val value: T
    get() = mutable.value

  /** Atomically replaces the current value. Equal values are conflated by StateFlow. */
  public fun set(value: T) {
    mutable.value = value
  }

  /**
   * Atomically updates the current value.
   *
   * [transform] can be re-evaluated when concurrent updates race; do not perform side effects in it.
   */
  public fun update(transform: (T) -> T) {
    mutable.update(transform)
  }

  /** Atomically updates the value and returns the value observed before the successful update. */
  public fun getAndUpdate(transform: (T) -> T): T = mutable.getAndUpdate(transform)

  /** Atomically updates the value and returns the resulting value. */
  public fun updateAndGet(transform: (T) -> T): T = mutable.updateAndGet(transform)

  /**
   * Performs a compare-and-set operation using StateFlow's equality-based comparison semantics.
   *
   * Returns false when [expect] does not equal the current value; otherwise stores [update] and
   * returns true. This operation is atomic with respect to other StateFlow updates.
   */
  public fun compareAndSet(
    expect: T,
    update: T,
  ): Boolean = mutable.compareAndSet(expect, update)
}
