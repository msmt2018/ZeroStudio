package com.zerostudio.idea.editor.presentation.rendering

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Produces a root-local bounding rectangle for a primary selection from exact measured visual-row
 * caret geometry. It never estimates glyph widths or reads document text.
 *
 * [viewportOriginInRoot] converts the layout viewport's local pixel coordinates into the floating
 * toolbar root's local pixel coordinates.
 */
class EditorSelectionAnchorGeometryMapper(
  private val geometryMapper: EditorLayoutGeometryMapper = EditorLayoutGeometryMapper(),
) {
  fun mapPrimarySelectionBounds(
    layout: EditorLayoutSnapshot,
    documentId: DocumentId,
    documentVersion: DocumentVersion,
    selection: TextRange,
    viewportOriginInRoot: Offset,
    gutterWidthPx: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
  ): Rect? {
    require(documentId == layout.documentId) {
      "Selection geometry must use the exact document identity that produced the layout"
    }
    require(documentVersion == layout.documentVersion) {
      "Selection geometry must use the exact document version that produced the layout"
    }
    require(viewportOriginInRoot.x.isFinite() && viewportOriginInRoot.y.isFinite()) {
      "Viewport root origin must be finite"
    }
    if (selection.isEmpty) return null

    val fragments = geometryMapper.mapSelections(
      layout = layout,
      selections = listOf(
        EditorSelectionRequest(
          documentVersion = documentVersion,
          range = selection,
          colorArgb = 0,
        ),
      ),
      gutterWidthPx = gutterWidthPx,
      viewportWidthPx = viewportWidthPx,
      viewportHeightPx = viewportHeightPx,
    )
    if (fragments.isEmpty()) return null

    val left = fragments.minOf(EditorDrawRect::leftPx) + viewportOriginInRoot.x
    val top = fragments.minOf(EditorDrawRect::topPx) + viewportOriginInRoot.y
    val right = fragments.maxOf(EditorDrawRect::rightPx) + viewportOriginInRoot.x
    val bottom = fragments.maxOf(EditorDrawRect::bottomPx) + viewportOriginInRoot.y
    if (left >= right || top >= bottom) return null
    return Rect(left, top, right, bottom)
  }
}
