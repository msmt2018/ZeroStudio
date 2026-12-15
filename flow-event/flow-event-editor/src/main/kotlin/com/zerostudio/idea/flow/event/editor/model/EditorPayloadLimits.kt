package com.zerostudio.idea.flow.event.editor.model

/** Hard upper bound for text embedded directly in one immutable event descriptor. */
public object EditorPayloadLimits {
  /**
   * Larger replacements must be represented by an immutable payload reference.
   *
   * This is a safety ceiling, not a target chunk size. A stream may configure a smaller limit.
   */
  public const val MAX_INLINE_REPLACEMENT_BYTES: Long = 64L * 1024L

  /** Aggregate inline text budget across all edits in one committed transaction. */
  public const val MAX_INLINE_CHANGE_BYTES: Long = 64L * 1024L

  /** Maximum number of inline edit descriptors before a referenced edit batch is required. */
  public const val MAX_EDIT_DESCRIPTORS_PER_CHANGE: Int = 4_096

  /** Maximum number of inline post-commit ranges carried by one change. */
  public const val MAX_CHANGED_RANGES_PER_CHANGE: Int = 4_096

  /** Maximum number of committed transactions in one transport batch. */
  public const val MAX_CHANGES_PER_BATCH: Int = 256

  /** Aggregate inline replacement budget across one transport batch. */
  public const val MAX_INLINE_BATCH_BYTES: Long = 256L * 1024L

  /** Aggregate descriptor count bound across one transport batch. */
  public const val MAX_EDIT_DESCRIPTORS_PER_BATCH: Int = 16_384

  /** Aggregate committed-range count bound across one transport batch. */
  public const val MAX_CHANGED_RANGES_PER_BATCH: Int = 16_384

  public const val MAX_CURSORS_PER_INSTANCE: Int = 256
  public const val MAX_SELECTIONS_PER_INSTANCE: Int = 256
  public const val MAX_RENDER_RANGES: Int = 256
  public const val MAX_COMPOSITION_BYTES: Long = 16L * 1024L
}
