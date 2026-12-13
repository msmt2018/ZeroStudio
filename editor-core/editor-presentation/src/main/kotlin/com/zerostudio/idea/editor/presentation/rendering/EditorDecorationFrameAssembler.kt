package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import java.util.Collections

/**
 * Resolves provider decorations into immutable, viewport-clipped paint geometry.
 *
 * The only accepted geometry source is the exact layout snapshot supplied by the caller. This
 * class does not read document text, infer glyph widths, access Piece Tree internals or retain
 * mutable provider state. Every endpoint must match a measured grapheme-safe caret stop.
 *
 * A decoration crossing wrapped visual rows is emitted once with one rectangle per visible
 * fragment. Fragments outside the current layout snapshot are intentionally omitted and will be
 * supplied when the corresponding viewport is assembled.
 */
class EditorDecorationFrameAssembler(
  private val styleResolver: (DecorationEntry) -> EditorDecorationPaintStyle?,
  private val visibleQuery: VisibleDecorationQuery = VisibleDecorationQuery(),
) {
  fun assemble(
    documentId: DocumentId,
    documentVersion: DocumentVersion,
    layout: EditorLayoutSnapshot,
    viewport: EditorRenderViewport,
    decorations: DecorationStoreSnapshot,
  ): List<EditorDecorationGeometry> {
    require(layout.documentVersion == documentVersion) {
      "Decoration layout must match the requested document version"
    }
    require(decorations.documentId == documentId) {
      "Decoration snapshot belongs to a different document"
    }
    require(decorations.documentVersion == documentVersion) {
      "Decoration snapshot must match the requested document version"
    }
    require(layout.visibleRange.start.byteOffset >= 0L)
    require(layout.visibleRange.end.byteOffset >= layout.visibleRange.start.byteOffset)
    require(layout.visualLines.all { line ->
      line.documentRange.start.byteOffset >= layout.visibleRange.start.byteOffset &&
        line.documentRange.end.byteOffset <= layout.visibleRange.end.byteOffset
    }) {
      "Every visual line must be contained in the layout's visible document range"
    }

    val entries = visibleQuery.query(
      snapshot = decorations,
      visibleRange = layout.visibleRange,
      limit = EditorDrawFrame.MAX_DECORATIONS,
    )
    val result = ArrayList<EditorDecorationGeometry>(entries.size)
    var fragmentCount = 0

    entries.forEach { entry ->
      val decoration = entry.decoration
      require(decoration.documentVersion == documentVersion) {
        "A provider decoration does not match its store snapshot version"
      }
      val paintStyle = styleResolver(entry) ?: return@forEach
      val fragments = resolveFragments(
        range = decoration.range,
        visualLines = layout.visualLines,
        gutterWidthPx = viewport.gutterWidthPx,
        viewportWidthPx = viewport.widthPx,
        viewportHeightPx = viewport.heightPx,
      )
      if (fragments.isEmpty()) return@forEach

      require(result.size < EditorDrawFrame.MAX_DECORATIONS) {
        "Visible decoration count exceeds the draw-frame budget"
      }
      fragmentCount = Math.addExact(fragmentCount, fragments.size)
      require(fragmentCount <= EditorDrawFrame.MAX_DECORATION_FRAGMENTS) {
        "Visible decoration fragments exceed the draw-frame budget"
      }
      result += EditorDecorationGeometry(
        decoration = decoration,
        fragments = fragments,
        style = paintStyle.style,
        colorArgb = paintStyle.colorArgb,
        backgroundArgb = paintStyle.backgroundArgb,
        thicknessPx = paintStyle.thicknessPx,
      )
    }

    return Collections.unmodifiableList(result)
  }

  private fun resolveFragments(
    range: TextRange,
    visualLines: List<VisualLineLayout>,
    gutterWidthPx: Float,
    viewportWidthPx: Float,
    viewportHeightPx: Float,
  ): List<EditorDrawRect> {
    if (range.isEmpty) return emptyList()
    val result = ArrayList<EditorDrawRect>()

    visualLines.forEach { line ->
      val start = maxOf(range.start.byteOffset, line.documentRange.start.byteOffset)
      val end = minOf(range.end.byteOffset, line.documentRange.end.byteOffset)
      if (start >= end) return@forEach

      val startStop = line.findStop(TextOffset(start), HitTestAffinity.AFTER)
        ?: line.findStop(TextOffset(start), HitTestAffinity.BEFORE)
        ?: return@forEach
      val endStop = line.findStop(TextOffset(end), HitTestAffinity.BEFORE)
        ?: line.findStop(TextOffset(end), HitTestAffinity.AFTER)
        ?: return@forEach

      val left = minOf(startStop.xPx, endStop.xPx).coerceIn(gutterWidthPx, viewportWidthPx)
      val right = maxOf(startStop.xPx, endStop.xPx).coerceIn(gutterWidthPx, viewportWidthPx)
      val top = line.topPx.coerceIn(0f, viewportHeightPx)
      val bottom = line.bottomPx.coerceIn(0f, viewportHeightPx)
      if (left < right && top < bottom) {
        require(result.size < EditorDrawFrame.MAX_DECORATION_FRAGMENTS) {
          "One decoration exceeds the visual-fragment budget"
        }
        result += EditorDrawRect(left, top, right, bottom, 0)
      }
    }
    return result
  }

  private fun VisualLineLayout.findStop(
    offset: TextOffset,
    affinity: HitTestAffinity,
  ) = caretStops.firstOrNull { it.offset == offset && it.affinity == affinity }
    ?: caretStops.firstOrNull { it.offset == offset }
}

/** Fully resolved visual style; provider metadata is interpreted only by the injected resolver. */
data class EditorDecorationPaintStyle(
  val style: EditorDecorationStyle,
  val colorArgb: Int,
  val backgroundArgb: Int? = null,
  val thicknessPx: Float = 1f,
) {
  init {
    require(thicknessPx.isFinite() && thicknessPx > 0f)
    require(style != EditorDecorationStyle.BACKGROUND || backgroundArgb != null) {
      "Background decorations require a resolved background color"
    }
  }
}
