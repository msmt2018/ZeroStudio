package com.zerostudio.idea.flow.event.core.api

/**
 * Capabilities a concrete publisher backend can truthfully provide.
 *
 * These are backend facts, not requests. A caller must validate requested delivery options
 * against this value before relying on replay, loss accounting, ordering, or durability.
 */
public data class EventPublisherCapabilities(
  public val replay: Boolean,
  public val lossyOverflow: Boolean,
  public val orderedPerPartition: Boolean,
  public val durable: Boolean,
  public val maxBufferCapacity: Int,
) {
  init {
    require(maxBufferCapacity >= 0) { "maxBufferCapacity must be non-negative" }
  }

  public fun requireSupports(
    replay: Boolean = false,
    lossyOverflow: Boolean = false,
    orderedPerPartition: Boolean = false,
    durable: Boolean = false,
    bufferCapacity: Int = 0,
  ) {
    require(!replay || this.replay) { "Backend does not support replay" }
    require(!lossyOverflow || this.lossyOverflow) { "Backend does not support lossy overflow" }
    require(!orderedPerPartition || this.orderedPerPartition) {
      "Backend does not guarantee per-partition ordering"
    }
    require(!durable || this.durable) { "Backend does not support durable delivery" }
    require(bufferCapacity in 0..maxBufferCapacity) {
      "Requested buffer capacity $bufferCapacity exceeds backend maximum $maxBufferCapacity"
    }
  }

  public companion object {
    /** Capabilities of a standalone SharedFlow broadcast stream. */
    public val IN_MEMORY_BROADCAST: EventPublisherCapabilities =
      EventPublisherCapabilities(
        replay = true,
        lossyOverflow = false,
        orderedPerPartition = false,
        durable = false,
        maxBufferCapacity = Int.MAX_VALUE,
      )

    /** Capabilities of the serialized, partitioned InMemoryEventBus backend. */
    public val IN_MEMORY_SCOPED_BUS: EventPublisherCapabilities =
      EventPublisherCapabilities(
        replay = false,
        lossyOverflow = false,
        orderedPerPartition = true,
        durable = false,
        maxBufferCapacity = Int.MAX_VALUE,
      )
  }
}
