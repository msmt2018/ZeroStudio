package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

/**
 * Stable, closeable lease over one immutable snapshot revision.
 *
 * Each read returns a caller-owned bounded UTF-8 byte array. Implementations must never return the
 * full document in one read and must reject offsets inside UTF-8 scalar boundaries.
 */
public interface DocumentSnapshotLease : AutoCloseable {
  public val descriptor: DocumentSnapshotDescriptor

  public suspend fun read(
    range: TextByteRange,
    maxBytes: Int,
  ): SnapshotChunk

  /** Releases this lease only; it never closes the snapshot provider or document owner. */
  override fun close()
}

public data class SnapshotChunk(
  public val range: TextByteRange,
  public val utf8Bytes: ByteArray,
  public val isComplete: Boolean,
) {
  init {
    require(utf8Bytes.isNotEmpty() || range.isEmpty) {
      "A non-empty snapshot range must contain bytes"
    }
    require(utf8Bytes.size.toLong() == range.length) {
      "Snapshot chunk byte count must match its actual range"
    }
  }
}
