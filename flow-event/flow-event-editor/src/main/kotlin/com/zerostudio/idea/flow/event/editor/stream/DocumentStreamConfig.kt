package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits

/** Bounded shared-buffer policy for one document stream. */
public data class DocumentStreamConfig(
  public val bufferCapacity: Int = 32,
  public val maxBufferedInlinePayloadBytes: Long = 8L * 1024L * 1024L,
  public val maxInlineBatchBytes: Long = EditorPayloadLimits.MAX_INLINE_BATCH_BYTES,
  public val maxBatchStructuralItems: Int = 4_096,
  public val maxBufferedStructuralItems: Int = 131_072,
  public val closeTimeoutMillis: Long = 5_000L,
) {
  init {
    require(bufferCapacity > 0)
    require(maxBufferedInlinePayloadBytes > 0L)
    require(maxInlineBatchBytes in 1L..EditorPayloadLimits.MAX_INLINE_BATCH_BYTES)
    require(maxBatchStructuralItems in 1..(
      EditorPayloadLimits.MAX_EDIT_DESCRIPTORS_PER_BATCH +
        EditorPayloadLimits.MAX_CHANGED_RANGES_PER_BATCH
      ))
    require(maxBufferedStructuralItems > 0)
    require(closeTimeoutMillis > 0L)
    require(Math.multiplyExact(bufferCapacity.toLong(), maxInlineBatchBytes) <= maxBufferedInlinePayloadBytes) {
      "Configured event-count capacity exceeds the inline-payload byte budget"
    }
    require(Math.multiplyExact(bufferCapacity, maxBatchStructuralItems) <= maxBufferedStructuralItems) {
      "Configured event-count capacity exceeds the structural-item budget"
    }
  }
}
