package com.zerostudio.idea.flow.event.core.delivery

import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.scope.EventScopeType

/**
 * Resolves a bounded buffer policy once when a topic/scope partition is created.
 *
 * The result is immutable for that partition's lifetime. Implementations must be deterministic
 * for equivalent inputs and must not retain topic or scope instances.
 */
public fun interface PartitionBufferPolicyResolver {
  public fun resolve(topic: EventTopic<*>, scopeType: EventScopeType): BufferPolicy

  public companion object {
    /** Uses the bus-level default capacity for every partition. */
    public val DEFAULT: PartitionBufferPolicyResolver =
      PartitionBufferPolicyResolver { _, _ -> BufferPolicy.Bounded }
  }
}
