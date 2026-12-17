package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotLease
import com.zerostudio.idea.flow.event.editor.recovery.SnapshotChunk
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Adapts the Editor API's immutable Piece Tree snapshot to the bounded Editor Flow recovery lease.
 * It does not materialize the document and owns only the acquired snapshot, never its document.
 */
internal class EditorDocumentSnapshotLease(
  private val snapshot: DocumentSnapshot,
  override val descriptor: DocumentSnapshotDescriptor,
) : DocumentSnapshotLease {
  private val closed = AtomicBoolean(false)

  override suspend fun readBounded(
    range: TextByteRange,
    maxBytes: Int,
  ): SnapshotChunk {
    check(!closed.get()) { "Snapshot lease is closed" }
    require(maxBytes > 0)
    require(range.endExclusive <= descriptor.byteLength)

    val chunk = snapshot.read(
      TextRange(TextOffset(range.start), TextOffset(range.endExclusive)),
      maxBytes,
    )
    val bytes = chunk.text.toByteArray(StandardCharsets.UTF_8)
    val actualRange = TextByteRange(
      start = chunk.range.start.byteOffset,
      endExclusive = chunk.range.end.byteOffset,
    )
    require(actualRange.start == range.start) {
      "Editor snapshot returned a chunk with an unexpected start offset"
    }
    require(actualRange.endExclusive <= range.endExclusive) {
      "Editor snapshot returned bytes outside the requested range"
    }
    require(bytes.size.toLong() == actualRange.length) {
      "Editor snapshot UTF-8 bytes do not match its reported byte range"
    }
    require(bytes.size <= maxBytes) {
      "Editor snapshot exceeded the requested byte budget"
    }
    return SnapshotChunk(actualRange, bytes, chunk.isComplete)
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) snapshot.close()
  }
}
