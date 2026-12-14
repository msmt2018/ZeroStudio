package com.zerostudio.idea.flow.event.editor.model

/** Hard upper bound for text embedded directly in one immutable event descriptor. */
public object EditorPayloadLimits {
  /**
   * Larger replacements must be represented by an immutable payload reference.
   *
   * This is a safety ceiling, not a target chunk size. A stream may configure a smaller limit.
   */
  public const val MAX_INLINE_REPLACEMENT_BYTES: Long = 64L * 1024L
}
