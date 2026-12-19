package com.zerostudio.idea.flow.event.contracts.common

/** Inclusive sequence interval represented without allocating an end value. */
public data class SequenceRange(
  public val firstSequence: Long,
  public val itemCount: Long,
) {
  init {
    require(firstSequence >= 0L) { "firstSequence must be non-negative" }
    require(itemCount > 0L) { "itemCount must be positive" }
    require(firstSequence <= Long.MAX_VALUE - (itemCount - 1L)) {
      "sequence range overflows Long"
    }
  }

  public val lastSequence: Long
    get() = firstSequence + (itemCount - 1L)
}
