package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.document.storage.PieceTreeCoordinateEncoding
import com.zerostudio.idea.editor.document.storage.PieceTreeUtf8CoordinateIndex

/**
 * Converts the public UTF-8 byte coordinate space to the Piece Tree's UTF-16 code-unit space.
 *
 * The bridge is bound to one document identity and one immutable coordinate-index revision.
 * It never treats a byte offset as a UTF-16 offset, and every conversion delegates scalar and
 * line-terminator boundary validation to the version-bound Piece Tree index.
 *
 * Instances must be discarded after a document commit. The underlying index independently
 * rejects access after its Piece Tree version changes, so retaining this bridge cannot silently
 * produce coordinates for a newer document revision.
 */
class DocumentCoordinateBridge(
  val documentId: DocumentId,
  val documentVersion: DocumentVersion,
  private val index: PieceTreeUtf8CoordinateIndex,
) {
  init {
    require(documentVersion.value <= Int.MAX_VALUE.toLong()) {
      "The current Piece Tree implementation cannot address versions beyond Int.MAX_VALUE"
    }
    require(index.version.toLong() == documentVersion.value) {
      "Coordinate index version does not match the document revision"
    }
  }

  /** Maps a canonical document byte offset to an absolute Piece Tree UTF-16 offset. */
  fun toPieceTreeUtf16Offset(offset: TextOffset): Int {
    val coordinate = index.coordinateAt(
      offset.byteOffset,
      PieceTreeCoordinateEncoding.UTF16,
    )
    return index.utf16OffsetAt(coordinate.line, coordinate.column)
  }

  /**
   * Maps an absolute Piece Tree UTF-16 offset back to a canonical UTF-8 byte offset.
   *
   * The line-start search uses the index's sparse checkpoints. The final conversion validates
   * the line-local column, rejecting offsets inside surrogate pairs, CRLF terminators, or beyond
   * the logical document.
   */
  fun toDocumentByteOffset(pieceTreeUtf16Offset: Int): TextOffset {
    require(pieceTreeUtf16Offset >= 0) { "Piece Tree offset must be non-negative" }

    var low = 0
    var high = index.lineCount - 1
    var resolvedLine = -1
    while (low <= high) {
      val middle = (low + high) ushr 1
      val lineStart = index.utf16OffsetAt(middle.toLong(), 0L)
      if (lineStart <= pieceTreeUtf16Offset) {
        resolvedLine = middle
        low = middle + 1
      } else {
        high = middle - 1
      }
    }
    require(resolvedLine >= 0) { "Piece Tree offset is outside the document" }

    val lineStart = index.utf16OffsetAt(resolvedLine.toLong(), 0L)
    val columnUtf16 = pieceTreeUtf16Offset.toLong() - lineStart.toLong()
    index.utf16OffsetAt(resolvedLine.toLong(), columnUtf16)

    return TextOffset(
      index.offsetAt(
        resolvedLine.toLong(),
        columnUtf16,
        PieceTreeCoordinateEncoding.UTF8,
      ),
    )
  }

  /** Converts a line/column coordinate to the canonical document byte offset. */
  fun toDocumentByteOffset(coordinate: TextCoordinate): TextOffset =
    TextOffset(
      index.offsetAt(
        coordinate.line,
        coordinate.column,
        coordinate.encoding.toPieceTreeEncoding(),
      ),
    )

  /** Converts a canonical document byte offset to an explicitly encoded line/column. */
  fun toDocumentCoordinate(
    offset: TextOffset,
    encoding: TextCoordinateEncoding,
  ): TextCoordinate {
    val coordinate = index.coordinateAt(offset.byteOffset, encoding.toPieceTreeEncoding())
    return TextCoordinate(coordinate.line, coordinate.column, encoding)
  }

  private fun TextCoordinateEncoding.toPieceTreeEncoding(): PieceTreeCoordinateEncoding =
    when (this) {
      TextCoordinateEncoding.UTF8 -> PieceTreeCoordinateEncoding.UTF8
      TextCoordinateEncoding.UTF16 -> PieceTreeCoordinateEncoding.UTF16
      TextCoordinateEncoding.UTF32 -> PieceTreeCoordinateEncoding.UTF32
    }
}
