package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.flow.Flow

/** Read-only view of a hot stream. Collection lifetime is owned by the caller's coroutine scope. */
public interface EventStream<out T> {
  public val flow: Flow<T>
}
