package com.zerostudio.idea.flow.event.core.stream

import com.zerostudio.idea.flow.event.core.delivery.BackpressurePolicy
import com.zerostudio.idea.flow.event.core.delivery.BufferPolicy
import com.zerostudio.idea.flow.event.core.delivery.DeliveryMode
import com.zerostudio.idea.flow.event.core.delivery.EventDeliveryOptions
import com.zerostudio.idea.flow.event.core.delivery.OverflowPolicy
import com.zerostudio.idea.flow.event.core.delivery.ReliabilityLevel

/**
 * Creates the core stream primitives with their distinct delivery contracts.
 *
 * The factory is stateless. It does not own created streams or their coroutine lifetimes; callers
 * retain ownership and must cancel/close channel-backed queues when their domain is shut down.
 *
 * The options overloads are capability checked. Unsupported loss, ordering, durability,
 * acknowledgement, replay, or producer-flow-control guarantees are rejected instead of being
 * silently mapped to a weaker coroutine primitive.
 */
public object EventStreamFactory {
  /** Creates a multi-subscriber broadcast stream with shared bounded-buffer semantics. */
  public fun <T> shared(
    config: EventStreamConfig = EventStreamConfig(),
  ): SharedEventStream<T> = SharedEventStream(config)

  /**
   * Creates a broadcast stream from delivery options supported by [SharedEventStream].
   *
   * This backend supports ephemeral in-process broadcast, bounded suspending backpressure, and
   * optional in-memory replay. It does not provide ordered concurrent-producer serialization,
   * lossy overflow accounting, persistence, acknowledgements, or durable replay.
   */
  public fun <T> shared(options: EventDeliveryOptions): SharedEventStream<T> {
    require(options.mode == DeliveryMode.BROADCAST) {
      "SharedEventStream requires BROADCAST delivery mode"
    }
    require(options.reliability == ReliabilityLevel.EPHEMERAL) {
      "SharedEventStream only supports EPHEMERAL reliability"
    }
    require(options.overflow == OverflowPolicy.SUSPEND) {
      "SharedEventStream only supports SUSPEND overflow"
    }
    require(options.backpressure == BackpressurePolicy.SUSPEND) {
      "SharedEventStream only supports suspending producer backpressure"
    }

    return SharedEventStream(
      EventStreamConfig(
        replay = options.replay,
        extraBufferCapacity = options.bufferCapacity,
      ),
    )
  }

  /**
   * Creates an explicitly lossy, bounded work queue for sampling and telemetry.
   *
   * Every evicted or rejected element is counted and reported through [onDropped]. This is a
   * competing-consumer queue, not a broadcast stream, and it must not carry terminal facts.
   */
  public fun <T> lossySampled(
    capacity: Int,
    overflow: OverflowPolicy,
    onDropped: ((T) -> Unit)? = null,
  ): LossySampledEventStream<T> = LossySampledEventStream(capacity, overflow, onDropped)

  /** Creates a lossy sampling queue after validating the complete delivery request. */
  public fun <T> lossySampled(
    options: EventDeliveryOptions,
    onDropped: ((T) -> Unit)? = null,
  ): LossySampledEventStream<T> {
    require(options.mode == DeliveryMode.WORK_QUEUE) {
      "LossySampledEventStream requires WORK_QUEUE delivery mode"
    }
    require(options.reliability == ReliabilityLevel.EPHEMERAL) {
      "LossySampledEventStream only supports EPHEMERAL reliability"
    }
    require(options.overflow == OverflowPolicy.DROP_OLDEST ||
      options.overflow == OverflowPolicy.DROP_LATEST) {
      "LossySampledEventStream requires DROP_OLDEST or DROP_LATEST"
    }
    require(options.backpressure != BackpressurePolicy.SUSPEND) {
      "LossySampledEventStream does not suspend producers"
    }
    require(options.replay == 0) { "LossySampledEventStream does not support replay" }
    require(options.bufferCapacity > 0) { "LossySampledEventStream requires positive capacity" }
    return LossySampledEventStream(options.bufferCapacity, options.overflow, onDropped)
  }

  /** Creates a conflated latest-value state stream. */
  public fun <T> state(initialValue: T): StateEventStream<T> = StateEventStream(initialValue)

  /**
   * Creates a state stream only for the exact latest-value contract supported by StateFlow.
   *
   * StateFlow has one current-value slot, equality conflation, and non-suspending atomic updates.
   * It cannot implement event history or per-update delivery guarantees.
   */
  public fun <T> state(
    initialValue: T,
    options: EventDeliveryOptions,
  ): StateEventStream<T> {
    require(options.mode == DeliveryMode.STATE) {
      "StateEventStream requires STATE delivery mode"
    }
    require(options.reliability == ReliabilityLevel.STATE) {
      "StateEventStream requires STATE reliability"
    }
    require(options.overflow == OverflowPolicy.CONFLATE) {
      "StateEventStream requires CONFLATE overflow"
    }
    require(options.backpressure == BackpressurePolicy.NONE) {
      "StateEventStream does not suspend producers"
    }
    require(options.bufferCapacity == 0 && options.replay == EventDeliveryOptions.STATE_REPLAY_CAPACITY) {
      "StateEventStream requires zero queue capacity and exactly one current-value slot"
    }

    return StateEventStream(initialValue)
  }

  /** Creates a competing-consumer work queue with suspending backpressure. */
  public fun <T> channel(
    bufferPolicy: BufferPolicy = BufferPolicy.Bounded,
  ): ChannelEventStream<T> = ChannelEventStream(bufferPolicy)

  /**
   * Creates a work queue from delivery options supported by [ChannelEventStream].
   *
   * The queue is process-local, FIFO, competing-consumer, and ephemeral. It does not acknowledge
   * completed work, persist accepted elements, or retry failed consumers.
   */
  public fun <T> channel(options: EventDeliveryOptions): ChannelEventStream<T> {
    require(options.mode == DeliveryMode.WORK_QUEUE) {
      "ChannelEventStream requires WORK_QUEUE delivery mode"
    }
    require(
      options.reliability == ReliabilityLevel.EPHEMERAL ||
        options.reliability == ReliabilityLevel.ORDERED,
    ) {
      "ChannelEventStream supports EPHEMERAL or FIFO ORDERED reliability"
    }
    require(options.overflow == OverflowPolicy.SUSPEND) {
      "ChannelEventStream only supports SUSPEND overflow"
    }
    require(options.backpressure == BackpressurePolicy.SUSPEND) {
      "ChannelEventStream only supports suspending producer backpressure"
    }
    require(options.replay == 0) {
      "ChannelEventStream does not support replay"
    }

    return ChannelEventStream(BufferPolicy(options.bufferCapacity))
  }
}
