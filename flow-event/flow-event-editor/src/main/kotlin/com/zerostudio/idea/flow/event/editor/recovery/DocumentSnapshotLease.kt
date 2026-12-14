package com.zerostudio.idea.flow.event.editor.recovery

import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor
import com.zerostudio.idea.flow.event.editor.model.TextByteRange

/**
 * Stable, closeable lease over one immutable snapshot revision.
 *
 * Each read returns a caller-owned bounded UTF-8 byte array. Implementations must never return the
 * full document in one read, must reject offsets inside UTF-8 scalar boundaries, and must make
 * close idempotent without closing the document owner.
 */
public interface DocumentSnapshotLease : AutoCloseable {
  public val descriptor: DocumentSnapshotDescriptor

  public suspend fun read(
    range: TextByteRange,
    maxBytes: Int,
  ): SnapshotChunk {
    require(maxBytes > 0) { "Snapshot read budget must be positive" }
    require(range.endExclusive <= descriptor.byteLength) {
      "Snapshot read range exceeds the leased snapshot length"
    }
    val chunk = readBounded(range, maxBytes)
    require(chunk.utf8Bytes.size <= maxBytes) {
      "Snapshot provider exceeded the requested byte budget"
    }
    require(chunk.range.start == range.start && chunk.range.endExclusive <= range.endExclusive) {
      "Snapshot provider returned bytes outside the requested range"
    }
    if (chunk.isComplete) {
      require(chunk.range.endExclusive == range.endExclusive) {
        "A complete snapshot chunk must cover the requested range"
      }
    }
    return chunk
  }

  /** Implementations return a caller-owned byte array and never materialize the full document. */
  public suspend fun readBounded(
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
