package com.zerostudio.idea.flow.event.editor.identity

/** Identifies one producer lifetime for a logical document stream. */
@JvmInline
public value class StreamGeneration(public val value: Long) : Comparable<StreamGeneration> {
  init {
    require(value >= 0L) { "StreamGeneration must be non-negative" }
  }

  override fun compareTo(other: StreamGeneration): Int = value.compareTo(other.value)

  public fun next(): StreamGeneration {
    check(value < Long.MAX_VALUE) { "StreamGeneration overflow" }
    return StreamGeneration(value + 1L)
  }

  public companion object {
    public val Initial: StreamGeneration = StreamGeneration(0L)
  }
}
