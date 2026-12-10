package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import org.eclipse.lsp4j.Position

/**
 * Converts canonical UTF-8 byte offsets to LSP's zero-based UTF-16 line/character coordinates.
 * Every conversion is bound to the immutable document snapshot supplied at construction.
 */
class LspPositionMapper(private val snapshot: DocumentSnapshot) {
  val documentVersion = snapshot.version

  suspend fun toEditorOffset(position: Position): TextOffset {
    require(position.line >= 0) { "LSP line must be non-negative" }
    require(position.character >= 0) { "LSP character must be non-negative" }
    return snapshot.offsetAt(
      TextPosition(position.line.toLong(), position.character),
    )
  }

  suspend fun toLspPosition(offset: TextOffset): Position {
    val position = snapshot.positionAt(offset)
    require(position.line <= Int.MAX_VALUE.toLong()) {
      "Document line exceeds the LSP4J Position integer range"
    }
    return Position().apply {
      line = position.line.toInt()
      character = position.columnUtf16
    }
  }

  suspend fun toEditorRange(range: org.eclipse.lsp4j.Range):
    com.zerostudio.idea.editor.api.model.TextRange {
    val start = toEditorOffset(range.start)
    val end = toEditorOffset(range.end)
    require(start.byteOffset <= end.byteOffset) { "LSP range maps to a reversed byte range" }
    return com.zerostudio.idea.editor.api.model.TextRange(start, end)
  }

  suspend fun toLspRange(
    range: com.zerostudio.idea.editor.api.model.TextRange,
  ): org.eclipse.lsp4j.Range = org.eclipse.lsp4j.Range().apply {
    start = toLspPosition(range.start)
    end = toLspPosition(range.end)
  }
}
