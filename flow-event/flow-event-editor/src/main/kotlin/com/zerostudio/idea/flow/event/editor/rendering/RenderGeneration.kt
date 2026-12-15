package com.zerostudio.idea.flow.event.editor.rendering

/** Monotonic desired-frame generation; only the latest generation may commit. */
@JvmInline
public value class RenderGeneration(public val value: Long) : Comparable<RenderGeneration> {
  init { require(value >= 0L) { "RenderGeneration must be non-negative" } }
  override fun compareTo(other: RenderGeneration): Int = value.compareTo(other.value)
  public fun next(): RenderGeneration {
    check(value < Long.MAX_VALUE) { "RenderGeneration overflow" }
    return RenderGeneration(value + 1L)
  }
  public companion object { public val Initial: RenderGeneration = RenderGeneration(0L) }
}
