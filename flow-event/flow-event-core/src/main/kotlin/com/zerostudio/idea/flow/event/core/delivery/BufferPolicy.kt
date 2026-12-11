package com.zerostudio.idea.flow.event.core.delivery

import kotlinx.coroutines.channels.BufferOverflow

/** Buffer policy is explicit and validated against SharedFlow's supported semantics. */
public data class BufferPolicy(
  val capacity: Int,
  val overflow: BufferOverflow = BufferOverflow.SUSPEND,
) {
  init {
    require(capacity >= 0) { "capacity must be non-negative" }
    require(capacity > 0 || overflow == BufferOverflow.SUSPEND) {
      "A zero-capacity stream cannot use a dropping overflow policy"
    }
  }

  public companion object {
    public val Rendezvous: BufferPolicy = BufferPolicy(0)
    public val Bounded: BufferPolicy = BufferPolicy(64)
  }
}
