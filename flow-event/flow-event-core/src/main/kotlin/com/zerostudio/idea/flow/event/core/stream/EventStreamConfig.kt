package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.channels.BufferOverflow

/**
 * Configuration for a multi-subscriber broadcast stream.
 *
 * The generic stream only supports suspending overflow. SharedFlow's lossy overflow modes do not
 * expose which values were dropped, so they cannot produce an honest admission result. A domain
 * that intentionally samples or coalesces values must provide explicit drop accounting instead.
 */
public data class EventStreamConfig(
  public val replay: Int = 0,
  public val extraBufferCapacity: Int = 64,
  public val overflow: BufferOverflow = BufferOverflow.SUSPEND,
) {
  init {
    require(replay >= 0) { "replay must be non-negative" }
    require(extraBufferCapacity >= 0) { "extraBufferCapacity must be non-negative" }
    require(replay <= Int.MAX_VALUE - extraBufferCapacity) {
      "replay + extraBufferCapacity exceeds the supported SharedFlow buffer size"
    }
    require(overflow == BufferOverflow.SUSPEND) {
      "SharedEventStream requires SUSPEND overflow; lossy delivery requires a dedicated stream"
    }
  }
}
