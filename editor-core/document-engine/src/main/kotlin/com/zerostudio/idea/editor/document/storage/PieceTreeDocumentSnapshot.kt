package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import x.github.module.piecetable.PieceTreeSnapshot
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Editor API snapshot backed by one immutable Piece Tree root and its matching sparse UTF-8 index.
 *
 * The Piece Tree's internal offsets are UTF-16 Int values. This adapter is the only boundary
 * that translates those offsets to the editor API's canonical UTF-8 Long offsets. Reads are
 * bounded and never flatten the complete document.
 */
class PieceTreeDocumentSnapshot internal constructor(
  documentId: DocumentId,
  indexedSnapshot: PieceTreeIndexedSnapshot,
  override val metadata: DocumentMetadata = DocumentMetadata(),
  documentVersion: DocumentVersion? = null,
) : DocumentSnapshot {
  private val closed = AtomicBoolean(false)
  @Volatile private var textSnapshot: PieceTreeSnapshot? = indexedSnapshot.snapshot
  @Volatile private var coordinateIndex: PieceTreeUtf8CoordinateIndex? = indexedSnapshot.coordinateIndex

  override val documentId: DocumentId = documentId
  override val version: DocumentVersion = documentVersion
    ?: DocumentVersion(indexedSnapshot.snapshot.versionId.toLong())
  override val byteLength: Long = indexedSnapshot.coordinateIndex.byteLength
  override val lineCount: Long = indexedSnapshot.coordinateIndex.lineCount.toLong()

  override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
    require(maxBytes > 0) { "maxBytes must be positive" }
    val (snapshot, index) = backing()
    require(range.end.byteOffset <= byteLength) { "Read range exceeds document length" }
    index.coordinateAt(range.start.byteOffset, PieceTreeCoordinateEncoding.UTF16)
    if (range.isEmpty) return TextChunk(range, "", true)

    val requestedEnd = minOf(
      range.end.byteOffset,
      Math.addExact(range.start.byteOffset, maxBytes.toLong()),
    )
    var actualEnd = requestedEnd
    var endCoordinate: PieceTreeTextCoordinate? = null
    while (actualEnd > range.start.byteOffset) {
      endCoordinate = try {
        index.coordinateAt(actualEnd, PieceTreeCoordinateEncoding.UTF16)
      } catch (_: IllegalArgumentException) {
        actualEnd--
        null
      }
      if (endCoordinate != null) break
    }

    val startCoordinate = index.coordinateAt(
      range.start.byteOffset,
      PieceTreeCoordinateEncoding.UTF16,
    )
    val startUtf16 = index.utf16OffsetAt(startCoordinate.line, startCoordinate.column)
    val endUtf16 = if (actualEnd == range.start.byteOffset) {
      startUtf16
    } else {
      val coordinate = requireNotNull(endCoordinate)
      index.utf16OffsetAt(coordinate.line, coordinate.column)
    }
    val text = snapshot.substring(startUtf16, endUtf16)
    val actualRange = TextRange(TextOffset(range.start.byteOffset), TextOffset(actualEnd))
    return TextChunk(
      range = actualRange,
      text = text,
      isComplete = actualEnd == range.end.byteOffset,
    )
  }

  override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
    val (_, index) = backing()
    val encoding = coordinate.encoding.toStorageEncoding()
    return TextOffset(index.offsetAt(coordinate.line, coordinate.column, encoding))
  }

  override suspend fun coordinateAt(
    offset: TextOffset,
    encoding: TextCoordinateEncoding,
  ): TextCoordinate {
    val (_, index) = backing()
    require(offset.byteOffset <= byteLength) { "Offset exceeds document length" }
    val result = index.coordinateAt(offset.byteOffset, encoding.toStorageEncoding())
    return TextCoordinate(result.line, result.column, encoding)
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      textSnapshot = null
      coordinateIndex = null
    }
  }

  private fun backing(): Pair<PieceTreeSnapshot, PieceTreeUtf8CoordinateIndex> {
    check(!closed.get()) { "Document snapshot is closed" }
    val snapshot = checkNotNull(textSnapshot) { "Document snapshot is closed" }
    val index = checkNotNull(coordinateIndex) { "Document snapshot is closed" }
    check(snapshot.versionId == index.version) {
      "Snapshot components do not belong to the same Piece Tree storage version"
    }
    return snapshot to index
  }

  private fun TextCoordinateEncoding.toStorageEncoding(): PieceTreeCoordinateEncoding =
    when (this) {
      TextCoordinateEncoding.UTF8 -> PieceTreeCoordinateEncoding.UTF8
      TextCoordinateEncoding.UTF16 -> PieceTreeCoordinateEncoding.UTF16
      TextCoordinateEncoding.UTF32 -> PieceTreeCoordinateEncoding.UTF32
    }
}
