package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Synchronous observer owned by exactly one FlowEventHub.
 *
 * Implementations must not perform blocking I/O, wait on external synchronization, publish
 * recursively into the observed Hub, or retain caller-owned payloads. Runtime isolates observer
 * exceptions from event delivery and closes the observer after Hub shutdown. Do not share one
 * observer instance between Hubs.
 */
public interface RuntimeEventObserver : AutoCloseable {
  public fun onObservation(observation: RuntimeEventObservation)

  override fun close()

  public companion object {
    /** No-op observer used when monitoring is not configured. */
    public val NONE: RuntimeEventObserver = object : RuntimeEventObserver {
      override fun onObservation(observation: RuntimeEventObservation) = Unit
      override fun close() = Unit
    }
  }
}
