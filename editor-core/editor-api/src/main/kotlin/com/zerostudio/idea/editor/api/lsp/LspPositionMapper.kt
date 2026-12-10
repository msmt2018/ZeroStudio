package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PositionEncodingKind

/**
 * Converts LSP4J positions to canonical UTF-8 byte offsets using the encoding negotiated for the
 * connected language server. Every conversion is bound to one immutable document snapshot.
 */
class LspPositionMapper(
  private val snapshot: DocumentSnapshot,
  val positionEncoding: PositionEncodingKind = PositionEncodingKind.UTF16,
) {
  val documentVersion = snapshot.version
  private val coordinateEncoding = positionEncoding.toCoordinateEncoding()

  suspend fun toEditorOffset(position: Position): TextOffset {
    require(position.line >= 0) { "LSP line must be non-negative" }
    require(position.character >= 0) { "LSP character must be non-negative" }
    return snapshot.offsetAt(
      TextCoordinate(
        line = position.line.toLong(),
        column = position.character.toLong(),
        encoding = coordinateEncoding,
      ),
    )
  }

  suspend fun toLspPosition(offset: TextOffset): Position {
    val coordinate = snapshot.coordinateAt(offset, coordinateEncoding)
    require(coordinate.line <= Int.MAX_VALUE.toLong()) {
      "Document line exceeds the LSP4J Position integer range"
    }
    require(coordinate.column <= Int.MAX_VALUE.toLong()) {
      "Document column exceeds the LSP4J Position integer range"
    }
    return Position().apply {
      line = coordinate.line.toInt()
      character = coordinate.column.toInt()
    }
  }

  suspend fun toEditorRange(range: org.eclipse.lsp4j.Range): TextRange {
    val start = toEditorOffset(range.start)
    val end = toEditorOffset(range.end)
    require(start.byteOffset <= end.byteOffset) { "LSP range maps to a reversed byte range" }
    return TextRange(start, end)
  }

  suspend fun toLspRange(range: TextRange): org.eclipse.lsp4j.Range =
    org.eclipse.lsp4j.Range().apply {
      start = toLspPosition(range.start)
      end = toLspPosition(range.end)
    }

  private fun PositionEncodingKind.toCoordinateEncoding(): TextCoordinateEncoding = when (this) {
    PositionEncodingKind.UTF8 -> TextCoordinateEncoding.UTF8
    PositionEncodingKind.UTF16 -> TextCoordinateEncoding.UTF16
    PositionEncodingKind.UTF32 -> TextCoordinateEncoding.UTF32
    else -> throw IllegalArgumentException("Unsupported LSP position encoding: $this")
  }
}
