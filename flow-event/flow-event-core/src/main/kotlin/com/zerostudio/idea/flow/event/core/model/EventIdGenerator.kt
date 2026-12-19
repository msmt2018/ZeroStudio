package com.zerostudio.idea.flow.event.core.model

/**
 * Supplies event identities at the event creation boundary.
 *
 * Implementations must be thread-safe when shared by concurrent publishers. The default generator
 * uses the process-local UUID v4 implementation on [EventId.random]; it is not a security token.
 */
public fun interface EventIdGenerator {
  public fun nextId(): EventId

  public companion object {
    /** Lock-free, thread-local random UUID v4 generator. */
    public val RANDOM_UUID: EventIdGenerator = EventIdGenerator(EventId::random)
  }
}
