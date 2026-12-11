package com.zerostudio.idea.flow.event.core.stream

import kotlinx.coroutines.channels.BufferOverflow

/**
 * Configuration for a broadcast stream.
 *
 * Lossy overflow modes are deliberately rejected: SharedFlow cannot report which values were
 * dropped, so they cannot support truthful admission results. Use a domain-specific lossy stream
 * with explicit drop accounting when loss is part of the contract.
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
      "replay + extraBufferCapacity must not overflow the SharedFlow buffer size"
    }
    require(overflow == BufferOverflow.SUSPEND) {
      "Shared event streams require SUSPEND overflow to preserve delivery accounting"
    }
  }
}
