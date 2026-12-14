package com.zerostudio.idea.flow.event.editor.identity

/** Monotonic revision of one EditorInstance's local view state. */
@JvmInline
public value class EditorViewRevision(public val value: Long) : Comparable<EditorViewRevision> {
  init { require(value >= 0L) { "EditorViewRevision must be non-negative" } }
  override fun compareTo(other: EditorViewRevision): Int = value.compareTo(other.value)
  public fun next(): EditorViewRevision {
    check(value < Long.MAX_VALUE) { "EditorViewRevision overflow" }
    return EditorViewRevision(value + 1L)
  }
  public companion object { public val Initial: EditorViewRevision = EditorViewRevision(0L) }
}
