package com.zerostudio.idea.flow.event.core.delivery

/**
 * Immutable, backend-neutral delivery contract.
 *
 * This value object describes requested semantics; it does not instantiate a stream or assert
 * that the selected backend supports every policy. A backend must validate its capabilities before
 * accepting this configuration and fail explicitly for unsupported guarantees.
 *
 * [bufferCapacity] is the bounded capacity beyond [replay] for broadcast backends, or queue
 * capacity for work queues. State streams do not use a queue capacity. [replay] is meaningful
 * only for broadcast backends; the state topology reserves one current-value slot.
 */
public data class EventDeliveryOptions(
  public val mode: DeliveryMode = DeliveryMode.BROADCAST,
  public val reliability: ReliabilityLevel = ReliabilityLevel.EPHEMERAL,
  public val overflow: OverflowPolicy = OverflowPolicy.SUSPEND,
  public val backpressure: BackpressurePolicy = BackpressurePolicy.SUSPEND,
  public val bufferCapacity: Int = DEFAULT_BUFFER_CAPACITY,
  public val replay: Int = DEFAULT_REPLAY,
) {
  init {
    require(bufferCapacity >= 0) { "bufferCapacity must be non-negative" }
    require(replay >= 0) { "replay must be non-negative" }
    require(replay <= Int.MAX_VALUE - bufferCapacity) {
      "replay + bufferCapacity exceeds the supported buffer size"
    }
    require(mode != DeliveryMode.WORK_QUEUE || replay == 0) {
      "WORK_QUEUE does not support broadcast replay"
    }
    require(mode != DeliveryMode.STATE || reliability == ReliabilityLevel.STATE) {
      "STATE mode requires STATE reliability"
    }
    require(mode != DeliveryMode.STATE || overflow == OverflowPolicy.CONFLATE) {
      "STATE mode requires CONFLATE overflow semantics"
    }
    require(mode != DeliveryMode.STATE || backpressure == BackpressurePolicy.NONE) {
      "STATE mode does not suspend producers for intermediate updates"
    }
    require(reliability != ReliabilityLevel.STATE || mode == DeliveryMode.STATE) {
      "STATE reliability requires STATE delivery mode"
    }
    require(mode != DeliveryMode.STATE || bufferCapacity == 0) {
      "STATE mode does not have a queue buffer capacity"
    }
    require(mode != DeliveryMode.STATE || replay == STATE_REPLAY_CAPACITY) {
      "STATE mode represents exactly one current value"
    }
  }

  public companion object {
    public const val DEFAULT_BUFFER_CAPACITY: Int = 64
    public const val DEFAULT_REPLAY: Int = 0
    public const val STATE_REPLAY_CAPACITY: Int = 1

    /** Options for shared broadcast with bounded capacity and suspending producers. */
    public val Broadcast: EventDeliveryOptions = EventDeliveryOptions()

    /** Options for a FIFO competing-consumer queue with suspending backpressure. */
    public val WorkQueue: EventDeliveryOptions =
      EventDeliveryOptions(mode = DeliveryMode.WORK_QUEUE)

    /** Options for a conflated latest-value state stream. */
    public val State: EventDeliveryOptions =
      EventDeliveryOptions(
        mode = DeliveryMode.STATE,
        reliability = ReliabilityLevel.STATE,
        overflow = OverflowPolicy.CONFLATE,
        backpressure = BackpressurePolicy.NONE,
        bufferCapacity = 0,
        replay = STATE_REPLAY_CAPACITY,
      )
  }
}
