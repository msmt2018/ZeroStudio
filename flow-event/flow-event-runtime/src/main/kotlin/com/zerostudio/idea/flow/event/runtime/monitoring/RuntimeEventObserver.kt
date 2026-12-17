package com.zerostudio.idea.flow.event.runtime.monitoring

/**
 * Synchronous observer owned by exactly one FlowEventHub.
 *
 * Implementations must not perform blocking I/O, wait on external synchronization, publish
 * recursively into the observed Hub, or retain caller-owned payloads. Runtime isolates observer
 * exceptions from event delivery and closes the observer after Hub shutdown. Calls may arrive
 * concurrently; custom implementations must provide their own thread safety. The built-in
 * EventMonitor serializes its own record/snapshot/close lifecycle. Do not share one
 * stateful observer instance between Hubs; the stateless [NONE] singleton is the safe exception.
 */
public interface RuntimeEventObserver : AutoCloseable {
  public fun onObservation(observation: RuntimeEventObservation)

  override fun close()

  public companion object {
    /** Stateless no-op singleton; safe to share between Hubs when monitoring is not configured. */
    public val NONE: RuntimeEventObserver = object : RuntimeEventObserver {
      override fun onObservation(observation: RuntimeEventObservation) = Unit
      override fun close() = Unit
    }
  }
}
