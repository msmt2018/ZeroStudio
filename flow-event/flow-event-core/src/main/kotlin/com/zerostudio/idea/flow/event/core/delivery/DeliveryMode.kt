package com.zerostudio.idea.flow.event.core.delivery

/**
 * Defines the consumption topology of a delivery stream.
 *
 * This is a semantic contract, not an instruction to silently substitute one coroutine primitive
 * for another. Implementations must preserve the selected topology and document their lifecycle.
 */
public enum class DeliveryMode {
  /**
   * Each active subscriber observes the published event according to the stream's shared-buffer
   * and replay contract. This is broadcast, not a durable per-subscriber queue.
   */
  BROADCAST,

  /**
   * Subscribers compete to receive work; each accepted element is consumed by at most one
   * receiver. Channel-backed streams implement this mode.
   */
  WORK_QUEUE,

  /**
   * Consumers observe the latest state. Equal values may be conflated and intermediate updates
   * are not guaranteed to be delivered.
   */
  STATE,
}
