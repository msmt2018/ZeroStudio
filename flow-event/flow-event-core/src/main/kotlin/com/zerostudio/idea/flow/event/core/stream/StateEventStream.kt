package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Conflated current-state holder. Intermediate values may be skipped by slow collectors by design.
 * The authoritative state owner remains the domain repository/store, not the event bus.
 */
public class StateEventStream<T>(initialValue: T) {
  private val mutable = MutableStateFlow(initialValue)

  public val state: StateFlow<T> = mutable.asStateFlow()
  public val value: T
    get() = mutable.value

  public fun set(value: T) {
    mutable.value = value
  }

  public fun update(transform: (T) -> T) {
    mutable.update(transform)
  }

  public fun compareAndSet(expect: T, update: T): Boolean =
    mutable.compareAndSet(expect, update)
}
