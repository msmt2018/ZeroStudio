package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Converts one immutable layout snapshot into the bounded paint payload consumed by
 * [EditorSurfaceRenderer]. Text is fetched only for measured visible runs through the
 * caller's version-pinned [DocumentSnapshot]; the assembler never owns or closes it.
 *
 * This is deliberately a frame boundary, not another layout engine: Compose-measured
 * positions, visual-row ownership and document ranges remain authoritative upstream.
 */
class EditorDrawFrameAssembler {
  suspend fun assemble(
    snapshot: DocumentSnapshot,
    layout: EditorLayoutSnapshot,
    style: EditorDrawFrameStyle,
    generation: Long,
    textPaintResolver: EditorDrawTextPaintResolver =
      EditorDrawTextPaintResolver { style.defaultTextPaint },
    gutterMarkersByLogicalLine: Map<Long, List<EditorGutterMarker>> = emptyMap(),
    selectionBackgrounds: List<EditorDrawRect> = emptyList(),
    carets: List<EditorCaretGeometry> = emptyList(),
    decorations: List<EditorDecorationGeometry> = emptyList(),
    whitespaceMarks: List<EditorWhitespaceMark> = emptyList(),
    indentGuides: List<EditorDrawRect> = emptyList(),
    errorStripe: EditorErrorStripeGeometry? = null,
    inlineWidgets: List<EditorInlineWidgetGeometry> = emptyList(),
  ): EditorDrawFrame {
    require(generation >= 0L)
    require(layout.documentId == snapshot.documentId) {
      "Layout and document snapshot identities must match before frame assembly"
    }
    require(layout.documentVersion == snapshot.version) {
      "Layout and document snapshot versions must match before frame assembly"
    }
    require(layout.visibleRange.start.byteOffset >= 0L)
    require(layout.visibleRange.end.byteOffset <= snapshot.byteLength) {
      "Layout range exceeds the document snapshot"
    }
    require(layout.visualLines.size <= EditorDrawFrame.MAX_VISIBLE_LINES) {
      "Layout contains more visual rows than the renderer can retain"
    }

    val visibleRows = layout.visualLines.filter { row ->
      row.bottomPx > 0f && row.topPx < style.viewportHeightPx
    }
    val drawLines = ArrayList<EditorDrawLine>(visibleRows.size)
    var totalTextUnits = 0
    var totalTextRuns = 0
    var totalGutterMarkers = 0
    var previousLogicalLine: Long? = null

    for ((visualLineIndex, row) in visibleRows.withIndex()) {
      require(row.logicalLine >= 0L)
      require(row.documentRange.start.byteOffset >= layout.visibleRange.start.byteOffset &&
        row.documentRange.end.byteOffset <= layout.visibleRange.end.byteOffset &&
        row.documentRange.end.byteOffset <= snapshot.byteLength) {
        "A visual row must remain inside the layout's visible document range"
      }
      val drawRuns = ArrayList<EditorDrawTextRun>(row.runs.size)
      for (run in row.runs) {
        val byteStart = run.range.start.byteOffset
        val byteEnd = run.range.end.byteOffset
        require(byteStart >= layout.visibleRange.start.byteOffset &&
          byteEnd <= layout.visibleRange.end.byteOffset &&
          byteStart >= row.documentRange.start.byteOffset &&
          byteEnd <= row.documentRange.end.byteOffset &&
          byteEnd <= snapshot.byteLength) {
          "A measured glyph run must remain inside the requested visible document range"
        }
        if (byteStart == byteEnd) continue

        val startCoordinate = snapshot.coordinateAt(
          run.range.start,
          TextCoordinateEncoding.UTF16,
        )
        val endCoordinate = snapshot.coordinateAt(
          run.range.end,
          TextCoordinateEncoding.UTF16,
        )
        require(startCoordinate.line == row.logicalLine &&
          endCoordinate.line == row.logicalLine &&
          endCoordinate.column > startCoordinate.column) {
          "Glyph runs must be scalar-safe ranges within their owning logical line"
        }
        val utf16Units = endCoordinate.column - startCoordinate.column
        require(utf16Units <= EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS.toLong()) {
          "A measured glyph run exceeds the renderer's bounded text-run size"
        }
        require(utf16Units <= EditorDrawFrame.MAX_TEXT_UNITS_PER_FRAME.toLong() - totalTextUnits) {
          "Visible glyph text exceeds the aggregate renderer payload budget"
        }
        require(totalTextRuns < EditorDrawFrame.MAX_TEXT_RUNS_PER_FRAME) {
          "Visible glyph run count exceeds the renderer payload budget"
        }

        val byteLength = Math.subtractExact(byteEnd, byteStart)
        require(byteLength in 1L..Int.MAX_VALUE.toLong()) {
          "Glyph run byte length is outside the bounded read range"
        }
        val chunk = snapshot.readBounded(run.range, byteLength.toInt())
        require(chunk.isComplete && chunk.range == run.range) {
          "DocumentSnapshot returned an incomplete or mismatched glyph run"
        }
        require(chunk.text.length.toLong() == utf16Units) {
          "Decoded glyph text does not match the measured UTF-16 range"
        }

        val paint = textPaintResolver.resolve(run.styleId)
        val rtl = run.xEndPx < run.xStartPx
        val left = minOf(run.xStartPx, run.xEndPx) + style.gutterWidthPx
        val right = maxOf(run.xStartPx, run.xEndPx) + style.gutterWidthPx
        drawRuns += EditorDrawTextRun(
          text = chunk.text,
          documentRange = run.range,
          xPx = left,
          rightPx = right,
          baselinePx = run.baselinePx,
          fontSizePx = paint.fontSizePx,
          colorArgb = paint.colorArgb,
          fontWeight = paint.fontWeight,
          letterSpacingPx = paint.letterSpacingPx,
          textDirection = if (rtl) EditorDrawTextDirection.RTL else EditorDrawTextDirection.LTR,
        )
        totalTextUnits = Math.addExact(totalTextUnits, chunk.text.length)
        totalTextRuns = Math.addExact(totalTextRuns, 1)
      }

      val beginsLogicalLine = previousLogicalLine != row.logicalLine
      val markers = if (beginsLogicalLine) gutterMarkersByLogicalLine[row.logicalLine].orEmpty() else emptyList()
      require(markers.size <= EditorDrawFrame.MAX_GUTTER_MARKERS_PER_LINE) {
        "A logical line has more gutter markers than the renderer permits"
      }
      totalGutterMarkers = Math.addExact(totalGutterMarkers, markers.size)
      require(totalGutterMarkers <= EditorDrawFrame.MAX_GUTTER_MARKERS_PER_FRAME) {
        "Gutter marker count exceeds the renderer payload budget"
      }

      drawLines += EditorDrawLine(
        visualLineIndex = visualLineIndex.toLong(),
        logicalLine = row.logicalLine,
        topPx = row.topPx,
        bottomPx = row.bottomPx,
        baselinePx = row.baselinePx,
        gutterLabel = if (beginsLogicalLine) Math.addExact(row.logicalLine, 1L).toString() else null,
        textRuns = drawRuns,
        gutterMarkers = markers,
      )
      previousLogicalLine = row.logicalLine
    }

    return EditorDrawFrame(
      documentVersion = snapshot.version,
      visibleRange = layout.visibleRange,
      viewportWidthPx = style.viewportWidthPx,
      viewportHeightPx = style.viewportHeightPx,
      gutterWidthPx = style.gutterWidthPx,
      backgroundArgb = style.backgroundArgb,
      gutterBackgroundArgb = style.gutterBackgroundArgb,
      lineNumberArgb = style.lineNumberArgb,
      gutterFontSizePx = style.gutterFontSizePx,
      gutterHorizontalPaddingPx = style.gutterHorizontalPaddingPx,
      gutterMarkerRadiusPx = style.gutterMarkerRadiusPx,
      gutterMarkerGapPx = style.gutterMarkerGapPx,
      lines = drawLines,
      selectionBackgrounds = selectionBackgrounds,
      generation = generation,
      carets = carets,
      decorations = decorations,
      whitespaceMarks = whitespaceMarks,
      indentGuides = indentGuides,
      errorStripe = errorStripe,
      inlineWidgets = inlineWidgets,
    )
  }
}

/** Immutable renderer configuration; dimensions and paint values are expressed in pixels. */
data class EditorDrawFrameStyle(
  val viewportWidthPx: Float,
  val viewportHeightPx: Float,
  val gutterWidthPx: Float,
  val backgroundArgb: Int,
  val gutterBackgroundArgb: Int,
  val lineNumberArgb: Int,
  val gutterFontSizePx: Float,
  val gutterHorizontalPaddingPx: Float,
  val gutterMarkerRadiusPx: Float,
  val gutterMarkerGapPx: Float,
  val defaultTextPaint: EditorDrawTextPaint = EditorDrawTextPaint(),
) {
  init {
    require(viewportWidthPx.isFinite() && viewportWidthPx > 0f)
    require(viewportHeightPx.isFinite() && viewportHeightPx > 0f)
    require(gutterWidthPx.isFinite() && gutterWidthPx in 0f..viewportWidthPx)
    require(gutterFontSizePx.isFinite() && gutterFontSizePx > 0f)
    require(gutterHorizontalPaddingPx.isFinite() && gutterHorizontalPaddingPx >= 0f)
    require(gutterMarkerRadiusPx.isFinite() && gutterMarkerRadiusPx > 0f)
    require(gutterMarkerGapPx.isFinite() && gutterMarkerGapPx >= 0f)
  }
}

data class EditorDrawTextPaint(
  val colorArgb: Int = 0xffd4d4d4.toInt(),
  val fontSizePx: Float = 14f,
  val fontWeight: Int = 400,
  val letterSpacingPx: Float = 0f,
) {
  init {
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(fontWeight in 1..1000)
    require(letterSpacingPx.isFinite())
  }
}

fun interface EditorDrawTextPaintResolver {
  fun resolve(styleId: String?): EditorDrawTextPaint
}
