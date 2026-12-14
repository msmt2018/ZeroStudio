package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.model.EditorPayloadLimits

/** Bounded shared-buffer policy for one document stream. */
public data class DocumentStreamConfig(
  public val bufferCapacity: Int = 32,
  public val maxBufferedBytes: Long = 8L * 1024L * 1024L,
  public val maxBatchBytes: Long = EditorPayloadLimits.MAX_INLINE_BATCH_BYTES,
  public val closeTimeoutMillis: Long = 5_000L,
) {
  init {
    require(bufferCapacity > 0)
    require(maxBufferedBytes > 0L)
    require(maxBatchBytes in 1L..EditorPayloadLimits.MAX_INLINE_BATCH_BYTES)
    require(closeTimeoutMillis > 0L)
    require(Math.multiplyExact(bufferCapacity.toLong(), maxBatchBytes) <= maxBufferedBytes) {
      "Configured event-count capacity exceeds the stream byte budget"
    }
  }
}
