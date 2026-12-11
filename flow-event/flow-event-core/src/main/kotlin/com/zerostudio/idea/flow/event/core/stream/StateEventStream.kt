package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.api.EventStream

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Conflated current-state holder. Intermediate values may be skipped by slow collectors by design.
 * The authoritative state owner remains the domain repository/store, not the event bus.
 */
public class StateEventStream<T>(initialValue: T) : EventStream<T> {
  private val mutable = MutableStateFlow(initialValue)

  override val flow: StateFlow<T> = mutable.asStateFlow()
  public val state: StateFlow<T> get() = flow
  public val value: T
    get() = mutable.value

  public fun set(value: T) {
    mutable.value = value
  }

  /**
   * Applies [transform] atomically. Under contention the transform may be evaluated more than
   * once, so it must be side-effect free.
   */
  public fun update(transform: (T) -> T) {
    while (true) {
      val current = mutable.value
      if (mutable.compareAndSet(current, transform(current))) return
    }
  }

  public fun compareAndSet(expect: T, update: T): Boolean =
    mutable.compareAndSet(expect, update)
}
