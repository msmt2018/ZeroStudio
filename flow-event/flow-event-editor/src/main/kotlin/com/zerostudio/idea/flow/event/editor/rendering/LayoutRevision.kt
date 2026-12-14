package com.zerostudio.idea.flow.event.editor.rendering

/** Monotonic layout result revision for one EditorInstance. */
@JvmInline
public value class LayoutRevision(public val value: Long) : Comparable<LayoutRevision> {
  init { require(value >= 0L) { "LayoutRevision must be non-negative" } }
  override fun compareTo(other: LayoutRevision): Int = value.compareTo(other.value)
  public fun next(): LayoutRevision {
    check(value < Long.MAX_VALUE) { "LayoutRevision overflow" }
    return LayoutRevision(value + 1L)
  }
  public companion object { public val Initial: LayoutRevision = LayoutRevision(0L) }
}
