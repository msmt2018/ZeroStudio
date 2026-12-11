package com.zerostudio.idea.editorcore.sora.cursor

import io.github.rosemoe.sora.text.Cursor as SoraCursor
import com.zerostudio.idea.editor.api.model.CursorAffinity
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.EditorCursor
import com.zerostudio.idea.editor.api.model.EditorCursorId
import com.zerostudio.idea.editor.api.model.TextOffset

/**
 * A UTF-16 position in the bounded Sora Content window.
 *
 * Sora line and column values are local to its Content instance. They are never global document
 * offsets and must be translated by a mapper tied to the exact document version/window.
 */
data class SoraCursorPosition(
  val line: Int,
  val columnUtf16: Int,
) {
  init {
    require(line >= 0)
    require(columnUtf16 >= 0)
  }
}

/**
 * Version-bound bridge between Sora's local UTF-16 coordinates and ZeroStudio's global UTF-8
 * byte-offset coordinate space.
 *
 * Implementations must reject positions outside the Sora window, positions that split a Unicode
 * scalar, and stale document versions. They must not flatten the full document to perform a map.
 */
interface SoraCursorCoordinateMapper {
  val documentVersion: DocumentVersion

  fun toDocumentOffset(position: SoraCursorPosition): TextOffset

  fun toSoraPosition(offset: TextOffset): SoraCursorPosition
}

/**
 * Adapts Sora's single directional Cursor to the independent ZeroStudio cursor contract.
 *
 * Sora Cursor is final, owns a Sora Content reference, and uses 32-bit line/column/index values.
 * Composition is therefore used instead of inheritance. This adapter is only for a bounded Sora
 * Content window; it is not the document's authoritative cursor store and does not implement
 * multiple cursors. Secondary ZeroStudio cursors remain owned by EditorCursorSet and the native
 * editor session.
 */
class SoraCursorAdapter {
  fun read(
    cursor: SoraCursor,
    cursorId: EditorCursorId,
    mapper: SoraCursorCoordinateMapper,
    expectedVersion: DocumentVersion,
  ): EditorCursor {
    requireVersion(mapper, expectedVersion)

    val left = SoraCursorPosition(cursor.getLeftLine(), cursor.getLeftColumn())
    val right = SoraCursorPosition(cursor.getRightLine(), cursor.getRightColumn())
    val reversed = cursor.isSelected() &&
      cursor.getSelectionDirection() == SoraCursor.DIRECTION_RTL

    val anchorPosition = if (reversed) right else left
    val activePosition = if (reversed) left else right

    return EditorCursor(
      id = cursorId,
      anchor = mapper.toDocumentOffset(anchorPosition),
      active = mapper.toDocumentOffset(activePosition),
      affinity = CursorAffinity.DOWNSTREAM,
    )
  }

  fun write(
    cursor: SoraCursor,
    state: EditorCursor,
    mapper: SoraCursorCoordinateMapper,
    expectedVersion: DocumentVersion,
  ) {
    requireVersion(mapper, expectedVersion)

    val anchor = mapper.toSoraPosition(state.anchor)
    val active = mapper.toSoraPosition(state.active)
    val anchorBeforeActive = compare(anchor, active) <= 0

    val left = if (anchorBeforeActive) anchor else active
    val right = if (anchorBeforeActive) active else anchor

    cursor.setLeft(left.line, left.columnUtf16)
    cursor.setRight(right.line, right.columnUtf16)
    cursor.setSelectionDirection(
      when {
        state.isCollapsed -> SoraCursor.DIRECTION_NONE
        anchorBeforeActive -> SoraCursor.DIRECTION_LTR
        else -> SoraCursor.DIRECTION_RTL
      },
    )
  }

  private fun requireVersion(
    mapper: SoraCursorCoordinateMapper,
    expectedVersion: DocumentVersion,
  ) {
    check(mapper.documentVersion == expectedVersion) {
      "Sora cursor mapping is stale: expected document version " +
        "${expectedVersion.value}, mapper version ${mapper.documentVersion.value}"
    }
  }

  private fun compare(left: SoraCursorPosition, right: SoraCursorPosition): Int {
    val lineComparison = left.line.compareTo(right.line)
    return if (lineComparison != 0) lineComparison
    else left.columnUtf16.compareTo(right.columnUtf16)
  }
}
