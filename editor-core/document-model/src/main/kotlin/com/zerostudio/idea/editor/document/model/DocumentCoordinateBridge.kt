package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeCoordinateEncoding
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer

/**
 * Version-bound bridge from the public UTF-8/Long document coordinate space to Piece Tree's
 * UTF-16/Int storage coordinate space.
 *
 * Each operation captures one sparse coordinate index and checks its version before returning.
 * The index itself rejects reads after the storage version changes. This class never casts or
 * truncates global byte offsets and never materializes the document text.
 */
internal class DocumentCoordinateBridge(
  private val documentId: DocumentId,
  private val storage: PieceTreeDocumentBuffer,
) {
  fun toPieceTreeOffset(
    expectedVersion: DocumentVersion,
    offset: TextOffset,
  ): PieceTreeUtf16Offset {
    val index = indexFor(expectedVersion)
    require(offset.byteOffset <= index.byteLength) { "Byte offset exceeds document length" }
    val coordinate = index.coordinateAt(offset.byteOffset, PieceTreeCoordinateEncoding.UTF16)
    val utf16Offset = index.utf16OffsetAt(coordinate.line, coordinate.column)
    return PieceTreeUtf16Offset(documentId, expectedVersion, offset, utf16Offset)
  }

  fun toPieceTreeRange(
    expectedVersion: DocumentVersion,
    range: TextRange,
  ): PieceTreeUtf16Range {
    val index = indexFor(expectedVersion)
    require(range.end.byteOffset <= index.byteLength) { "Edit range exceeds document length" }

    // Resolve both endpoints through the same immutable index. A concurrent edit makes the
    // version-bound index reject the operation rather than returning a mixed-version range.
    val startCoordinate = index.coordinateAt(
      range.start.byteOffset,
      PieceTreeCoordinateEncoding.UTF16,
    )
    val endCoordinate = index.coordinateAt(
      range.end.byteOffset,
      PieceTreeCoordinateEncoding.UTF16,
    )
    val start = index.utf16OffsetAt(startCoordinate.line, startCoordinate.column)
    val end = index.utf16OffsetAt(endCoordinate.line, endCoordinate.column)
    require(start <= end) { "Mapped Piece Tree range is reversed" }

    return PieceTreeUtf16Range(documentId, expectedVersion, range, start, end)
  }

  private fun indexFor(expectedVersion: DocumentVersion) =
    storage.createUtf8CoordinateIndex().also { index ->
      check(index.version.toLong() == expectedVersion.value) {
        "Coordinate bridge version mismatch: expected $expectedVersion, storage is at ${index.version}"
      }
    }
}

internal data class PieceTreeUtf16Offset(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val source: TextOffset,
  val utf16Offset: Int,
)

internal data class PieceTreeUtf16Range(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  val source: TextRange,
  val startUtf16Offset: Int,
  val endUtf16Offset: Int,
) {
  init {
    require(startUtf16Offset >= 0)
    require(endUtf16Offset >= startUtf16Offset)
  }
}
