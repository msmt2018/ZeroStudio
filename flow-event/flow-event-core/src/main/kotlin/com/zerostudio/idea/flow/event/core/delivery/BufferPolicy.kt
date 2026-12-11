package com.zerostudio.idea.flow.event.core.delivery

/**
 * Bounded shared-buffer capacity for an in-process broadcast partition.
 *
 * This core implementation intentionally supports suspending backpressure only. Lossy overflow
 * policies are not exposed until an implementation can report their loss semantics explicitly.
 */
public data class BufferPolicy(
  val capacity: Int = DEFAULT_CAPACITY,
) {
  init {
    require(capacity >= 0) { "capacity must be non-negative" }
  }

  public companion object {
    public const val DEFAULT_CAPACITY: Int = 64
    public val Rendezvous: BufferPolicy = BufferPolicy(0)
    public val Bounded: BufferPolicy = BufferPolicy(DEFAULT_CAPACITY)
  }
}
