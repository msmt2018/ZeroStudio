package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout

/**
 * Converts a version-matched, viewport-bounded layout snapshot into the immutable paint model.
 *
 * This is the only renderer-side component that reads glyph text. Every read is performed through
 * the caller's leased DocumentSnapshot and is limited to one TextRunLayout byte range. The complete
 * document is never flattened, and no Piece Tree implementation detail is referenced here.
 *
 * The assembler intentionally fails closed when the layout and snapshot versions differ, a run
 * cannot be read completely, or the aggregate visible source budget is exceeded. Publishing a
 * partially populated frame would make missing text look like valid document content.
 */
class EditorDrawFrameAssembler(
  private val textStyleResolver: (styleId: String?) -> EditorDrawTextStyle,
  private val gutterMarkerProvider: (logicalLine: Long) -> List<EditorGutterMarker> = { emptyList() },
  private val geometryMapper: EditorLayoutGeometryMapper = EditorLayoutGeometryMapper(),
  private val gutterLabelProvider: (logicalLine: Long) -> String? = { line ->
    if (line == Long.MAX_VALUE) null else (line + 1L).toString()
  },
  private val decorationFrameAssembler: EditorDecorationFrameAssembler? = null,
) {
  /**
   * Builds one complete frame from the exact snapshot used by the layout pass.
   *
   * The caller owns [snapshot] and must keep its lease open until this suspend call completes.
   * [viewport] contains physical-pixel presentation values already resolved by the host.
   */
  suspend fun assemble(
    snapshot: DocumentSnapshot,
    layout: EditorLayoutSnapshot,
    viewport: EditorRenderViewport,
    generation: Long,
    selections: List<EditorSelectionRequest> = emptyList(),
    carets: List<EditorCaretRequest> = emptyList(),
    decorationSnapshot: DecorationStoreSnapshot? = null,
  ): EditorDrawFrame {
    require(snapshot.documentId == layout.documentId) {
      "Layout and document snapshot identities must match"
    }
    require(snapshot.version == layout.documentVersion) {
      "Layout and document snapshot versions must match"
    }
    require(generation >= 0L)
    require(layout.visibleRange.start.byteOffset >= 0L)
    require(layout.visibleRange.end.byteOffset <= snapshot.byteLength)
    require(layout.visualLines.size <= EditorDrawFrame.MAX_VISIBLE_LINES) {
      "Layout contains more visual lines than one render frame can publish"
    }

    val outputLines = ArrayList<EditorDrawLine>(layout.visualLines.size)
    var sourceBytes = 0L
    var textRunCount = 0L
    var textUnits = 0L
    var lastMarkerLogicalLine: Long? = null

    layout.visualLines.forEachIndexed { _, visualLine ->
      if (visualLine.bottomPx < 0f || visualLine.topPx > viewport.heightPx) {
        return@forEachIndexed
      }
      require(
        visualLine.documentRange.start.byteOffset >= layout.visibleRange.start.byteOffset &&
          visualLine.documentRange.end.byteOffset <= layout.visibleRange.end.byteOffset,
      ) {
        "Visual line range must be contained in the layout visible range"
      }
      require(visualLine.documentRange.end.byteOffset <= snapshot.byteLength)

      val drawRuns = ArrayList<EditorDrawTextRun>(visualLine.runs.size)
      visualLine.runs.forEach { run ->
        require(
          run.range.start.byteOffset >= visualLine.documentRange.start.byteOffset &&
            run.range.end.byteOffset <= visualLine.documentRange.end.byteOffset,
        ) {
          "Text run range must be contained in its visual line"
        }
        val byteCount = run.range.end.byteOffset - run.range.start.byteOffset
        require(byteCount >= 0L && byteCount <= MAX_TEXT_RUN_SOURCE_BYTES.toLong()) {
          "A text run exceeds the bounded renderer source-window budget"
        }
        sourceBytes = Math.addExact(sourceBytes, byteCount)
        require(sourceBytes <= MAX_FRAME_SOURCE_BYTES) {
          "Visible glyph source exceeds the aggregate renderer read budget"
        }

        val text = if (byteCount == 0L) {
          ""
        } else {
          val requested = run.range
          val chunk = snapshot.readBounded(requested, byteCount.toInt())
          require(chunk.isComplete && chunk.range == requested) {
            "DocumentSnapshot returned an incomplete glyph run; refusing to publish a partial frame"
          }
          chunk.text
        }
        require(text.length <= EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS) {
          "A glyph run exceeds the frame's UTF-16 text-run budget"
        }
        textUnits = Math.addExact(textUnits, text.length.toLong())
        require(textUnits <= EditorDrawFrame.MAX_TEXT_UNITS_PER_FRAME.toLong()) {
          "Visible glyph text exceeds the aggregate frame text budget"
        }
        textRunCount++
        require(textRunCount <= EditorDrawFrame.MAX_TEXT_RUNS_PER_FRAME.toLong()) {
          "Visible glyph run count exceeds the frame budget"
        }

    val style = textStyleResolver(run.styleId)
        drawRuns += EditorDrawTextRun(
          text = text,
          documentRange = run.range,
          xPx = minOf(run.xStartPx, run.xEndPx),
          rightPx = maxOf(run.xStartPx, run.xEndPx),
          baselinePx = run.baselinePx,
          fontSizePx = style.fontSizePx,
          colorArgb = style.colorArgb,
          fontWeight = style.fontWeight,
          letterSpacingPx = style.letterSpacingPx,
          textDirection = if (run.xEndPx < run.xStartPx) {
            EditorDrawTextDirection.RTL
          } else {
            EditorDrawTextDirection.LTR
          },
        )
      }

      val markers = if (lastMarkerLogicalLine != visualLine.logicalLine) {
        lastMarkerLogicalLine = visualLine.logicalLine
        gutterMarkerProvider(visualLine.logicalLine)
      } else {
        emptyList()
      }
      require(markers.size <= EditorDrawFrame.MAX_GUTTER_MARKERS_PER_LINE) {
        "Gutter marker provider exceeded the per-line marker budget"
      }
      val gutterLabel = if (visualLine.fragmentIndex == 0) {
        gutterLabelProvider(visualLine.logicalLine)
      } else {
        null
      }
      require(gutterLabel == null || gutterLabel.length <= MAX_GUTTER_LABEL_UTF16_UNITS) {
        "Gutter line labels exceed the bounded label payload"
      }
      outputLines += visualLine.toDrawLine(
        visualIndex = outputLines.size,
        textRuns = drawRuns,
        markers = markers,
        gutterLabel = gutterLabel,
      )
    }

    val decorationGeometry = decorationSnapshot?.let { storeSnapshot ->
      requireNotNull(decorationFrameAssembler) {
        "A decoration snapshot requires an EditorDecorationFrameAssembler"
      }.assemble(
        documentId = snapshot.documentId,
        documentVersion = snapshot.version,
        layout = layout,
        viewport = viewport,
        decorations = storeSnapshot,
      )
    }.orEmpty()

    return EditorDrawFrame(
      documentId = snapshot.documentId,
      documentVersion = snapshot.version,
      visibleRange = layout.visibleRange,
      viewportWidthPx = viewport.widthPx,
      viewportHeightPx = viewport.heightPx,
      gutterWidthPx = viewport.gutterWidthPx,
      backgroundArgb = viewport.backgroundArgb,
      gutterBackgroundArgb = viewport.gutterBackgroundArgb,
      lineNumberArgb = viewport.lineNumberArgb,
      gutterFontSizePx = viewport.gutterFontSizePx,
      gutterHorizontalPaddingPx = viewport.gutterHorizontalPaddingPx,
      gutterMarkerRadiusPx = viewport.gutterMarkerRadiusPx,
      gutterMarkerGapPx = viewport.gutterMarkerGapPx,
      lines = outputLines,
      selectionBackgrounds = geometryMapper.mapSelections(
        layout = layout,
        selections = selections,
        gutterWidthPx = viewport.gutterWidthPx,
        viewportWidthPx = viewport.widthPx,
        viewportHeightPx = viewport.heightPx,
      ),
      carets = geometryMapper.mapCarets(
        layout = layout,
        carets = carets,
        gutterWidthPx = viewport.gutterWidthPx,
        viewportWidthPx = viewport.widthPx,
        viewportHeightPx = viewport.heightPx,
      ),
      decorations = decorationGeometry,
      generation = generation,
    )
  }

  private fun VisualLineLayout.toDrawLine(
    visualIndex: Int,
    textRuns: List<EditorDrawTextRun>,
    markers: List<EditorGutterMarker>,
    gutterLabel: String?,
  ) = EditorDrawLine(
    visualLineIndex = visualIndex.toLong(),
    logicalLine = logicalLine,
    topPx = topPx,
    bottomPx = bottomPx,
    baselinePx = baselinePx,
    gutterLabel = gutterLabel,
    textRuns = textRuns,
    gutterMarkers = markers,
  )

  companion object {
    /** Maximum UTF-8 bytes for one run whose UTF-16 length is bounded to 16 Ki units. */
    const val MAX_TEXT_RUN_SOURCE_BYTES: Int =
      EditorDrawFrame.MAX_TEXT_RUN_UTF16_UNITS * 4

    /** Hard upper bound on all UTF-8 source bytes materialized for one visible frame. */
    const val MAX_FRAME_SOURCE_BYTES: Long =
      EditorDrawFrame.MAX_TEXT_UNITS_PER_FRAME.toLong() * 4L
    const val MAX_GUTTER_LABEL_UTF16_UNITS: Int = 64
  }
}

/** Fully resolved viewport paint settings; dimensions and text metrics are physical pixels. */
data class EditorRenderViewport(
  val widthPx: Float,
  val heightPx: Float,
  val gutterWidthPx: Float,
  val backgroundArgb: Int,
  val gutterBackgroundArgb: Int,
  val lineNumberArgb: Int,
  val gutterFontSizePx: Float,
  val gutterHorizontalPaddingPx: Float,
  val gutterMarkerRadiusPx: Float,
  val gutterMarkerGapPx: Float,
) {
  init {
    require(widthPx.isFinite() && widthPx > 0f)
    require(heightPx.isFinite() && heightPx > 0f)
    require(gutterWidthPx.isFinite() && gutterWidthPx >= 0f && gutterWidthPx <= widthPx)
    require(gutterFontSizePx.isFinite() && gutterFontSizePx > 0f)
    require(gutterHorizontalPaddingPx.isFinite() && gutterHorizontalPaddingPx >= 0f)
    require(gutterMarkerRadiusPx.isFinite() && gutterMarkerRadiusPx > 0f)
    require(gutterMarkerGapPx.isFinite() && gutterMarkerGapPx >= 0f)
  }
}

/** Resolved glyph style for one layout style identifier. */
data class EditorDrawTextStyle(
  val colorArgb: Int,
  val fontSizePx: Float,
  val fontWeight: Int = 400,
  val letterSpacingPx: Float = 0f,
) {
  init {
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(fontWeight in 1..1000)
    require(letterSpacingPx.isFinite())
  }
}