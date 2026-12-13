package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Converts a version-bound layout snapshot and bounded Piece Tree snapshot reads into a paint
 * frame. This is the only rendering-layer component that reads document text.
 *
 * Reads are performed once per visible visual-line range, never once per glyph run. The decoded
 * window is indexed by canonical UTF-8 byte boundaries so bidi/style runs can be sliced without
 * rescanning the source for every run. The caller retains ownership of [DocumentSnapshot].
 */
public class EditorDrawFrameAssembler(
  private val textStyleResolver: EditorTextStyleResolver = EditorTextStyleResolver { _, defaults -> defaults },
  private val maxSourceBytesPerFrame: Long = DEFAULT_MAX_SOURCE_BYTES_PER_FRAME,
  private val maxSourceBytesPerVisualLine: Int = DEFAULT_MAX_SOURCE_BYTES_PER_VISUAL_LINE,
) {
  init {
    require(maxSourceBytesPerFrame in 1L..DEFAULT_MAX_SOURCE_BYTES_PER_FRAME) {
      "maxSourceBytesPerFrame must be within the hard frame read budget"
    }
    require(maxSourceBytesPerVisualLine in 1..DEFAULT_MAX_SOURCE_BYTES_PER_VISUAL_LINE) {
      "maxSourceBytesPerVisualLine must be within the hard visual-line read budget"
    }
  }

  /**
   * Builds one immutable draw frame for [layout].
   *
   * A stale snapshot, incomplete provider read, range mismatch, non-scalar UTF-8 boundary or
   * exceeded budget is rejected. The renderer must not silently draw partial or revision-mixed
   * text. Coroutine cancellation from the snapshot provider is allowed to propagate unchanged.
   */
  public suspend fun assemble(
    snapshot: DocumentSnapshot,
    layout: EditorLayoutSnapshot,
    style: EditorDrawFrameStyle,
    overlays: EditorDrawFrameOverlay? = null,
  ): EditorDrawFrame {
    require(layout.documentId == snapshot.documentId) {
      "Layout snapshot is not bound to document ${snapshot.documentId.value}"
    }
    require(snapshot.version == layout.documentVersion) {
      "Layout version ${layout.documentVersion.value} does not match snapshot version ${snapshot.version.value}"
    }
    require(layout.visibleRange.end.byteOffset <= snapshot.byteLength) {
      "Layout visible range exceeds the snapshot byte length"
    }
    require(layout.visualLines.size <= EditorDrawFrame.MAX_VISIBLE_LINES) {
      "Layout visual-line count exceeds the draw-frame budget"
    }

    val overlay = overlays ?: EditorDrawFrameOverlay.empty(snapshot.documentId, layout.documentVersion)
    require(overlay.documentId == snapshot.documentId) {
      "Overlay document ${overlay.documentId?.value ?: "<unbound>"} does not match snapshot document ${snapshot.documentId.value}"
    }
    require(overlay.documentVersion == layout.documentVersion) {
      "Overlay version ${overlay.documentVersion.value} does not match layout version ${layout.documentVersion.value}"
    }

    var totalReadBytes = 0L
    val drawLines = ArrayList<EditorDrawLine>(layout.visualLines.size)

    layout.visualLines.forEachIndexed { visualIndex, visualLine ->
      validateLineRange(layout.visibleRange, visualLine)

      // The frame contains only visible or partially visible rows. Layout may retain a small
      // overscan margin for navigation; those rows are not read or copied into the paint payload.
      if (visualLine.bottomPx < 0f || visualLine.topPx > style.viewportHeightPx) {
        return@forEachIndexed
      }

      val drawRuns = when {
        visualLine.documentRange.isEmpty -> {
          require(visualLine.runs.all { run ->
            run.range.isEmpty &&
              run.range.start.byteOffset == visualLine.documentRange.start.byteOffset
          }) {
            "An empty visual line cannot contain non-empty text runs"
          }
          emptyList()
        }
        visualLine.runs.isEmpty() -> emptyList()
        else -> {
        val requestedBytes = visualLine.documentRange.length
        require(requestedBytes <= maxSourceBytesPerVisualLine.toLong()) {
          "Visual line ${visualLine.logicalLine}/${visualLine.fragmentIndex} exceeds the bounded source-window budget; layout must segment it"
        }
        totalReadBytes = Math.addExact(totalReadBytes, requestedBytes)
        require(totalReadBytes <= maxSourceBytesPerFrame) {
          "Visible frame source reads exceed the aggregate byte budget"
        }

        val chunk = snapshot.readBounded(
          range = visualLine.documentRange,
          maxBytes = requestedBytes.toInt(),
        )
        require(chunk.range == visualLine.documentRange) {
          "Snapshot provider returned a different range for visual line ${visualLine.logicalLine}/${visualLine.fragmentIndex}"
        }
        require(chunk.isComplete) {
          "Snapshot provider returned an incomplete visual-line window"
        }

        val boundaries = Utf8BoundaryIndex(
          text = chunk.text,
          expectedByteLength = requestedBytes.toInt(),
        )
        visualLine.runs.mapNotNull { run ->
          require(run.range.start.byteOffset >= visualLine.documentRange.start.byteOffset &&
            run.range.end.byteOffset <= visualLine.documentRange.end.byteOffset) {
            "A text run lies outside its visual-line source window"
          }
          if (run.range.isEmpty) {
            null
          } else {
            val startByte = run.range.start.byteOffset - visualLine.documentRange.start.byteOffset
            val endByte = run.range.end.byteOffset - visualLine.documentRange.start.byteOffset
            val startUtf16 = boundaries.utf16IndexAt(startByte)
            val endUtf16 = boundaries.utf16IndexAt(endByte)
            require(startUtf16 <= endUtf16) { "Text run source boundaries are reversed" }

            val runText = chunk.text.substring(startUtf16, endUtf16)
            val resolvedStyle = textStyleResolver.resolve(run.styleId, style.defaultTextStyle)
            EditorDrawTextRun(
              text = runText,
              documentRange = run.range,
              xPx = run.xStartPx,
              rightPx = run.xEndPx,
              baselinePx = run.baselinePx,
              fontSizePx = resolvedStyle.fontSizePx,
              colorArgb = resolvedStyle.colorArgb,
              fontWeight = resolvedStyle.fontWeight,
              letterSpacingPx = resolvedStyle.letterSpacingPx,
            )
          }
        }
      }

      val lineNumber = if (style.showLineNumbers && visualLine.fragmentIndex == 0) {
        Math.addExact(visualLine.logicalLine, 1L).toString()
      } else {
        null
      }
      val gutterMarkers = if (visualLine.fragmentIndex == 0) {
        overlay.gutterMarkersByLogicalLine[visualLine.logicalLine].orEmpty()
      } else {
        emptyList()
      }

      drawLines += EditorDrawLine(
        visualLineIndex = visualIndex.toLong(),
        logicalLine = visualLine.logicalLine,
        topPx = visualLine.topPx,
        bottomPx = visualLine.bottomPx,
        baselinePx = visualLine.baselinePx,
        gutterLabel = lineNumber,
        textRuns = drawRuns,
        gutterMarkers = gutterMarkers,
      )
    }

    return EditorDrawFrame(
      documentVersion = layout.documentVersion,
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
      selectionBackgrounds = overlay.selectionBackgrounds,
      generation = overlay.generation,
      carets = overlay.carets,
      decorations = overlay.decorations,
      whitespaceMarks = overlay.whitespaceMarks,
      indentGuides = overlay.indentGuides,
      errorStripe = overlay.errorStripe,
      inlineWidgets = overlay.inlineWidgets,
      documentId = snapshot.documentId,
    )
  }

  private fun validateLineRange(visibleRange: TextRange, line: VisualLineLayout) {
    require(line.logicalLine >= 0L && line.fragmentIndex >= 0) {
      "Visual-line identity must be non-negative"
    }
    require(line.documentRange.start.byteOffset >= visibleRange.start.byteOffset &&
      line.documentRange.end.byteOffset <= visibleRange.end.byteOffset) {
      "Visual-line source range lies outside the layout visible range"
    }
  }

  private class Utf8BoundaryIndex(
    text: String,
    expectedByteLength: Int,
  ) {
    private val byteOffsets = IntArray(text.length + 1)
    private val utf16Offsets = IntArray(text.length + 1)
    private val boundaryCount: Int
    private val totalByteLength: Int

    init {
      var utf16Offset = 0
      var byteOffset = 0
      var count = 0

      while (utf16Offset < text.length) {
        byteOffsets[count] = byteOffset
        utf16Offsets[count] = utf16Offset
        count++

        val first = text[utf16Offset]
        val codePoint: Int
        val charCount: Int
        when {
          Character.isHighSurrogate(first) -> {
            require(utf16Offset + 1 < text.length &&
              Character.isLowSurrogate(text[utf16Offset + 1])) {
              "Snapshot text contains an unpaired high surrogate"
            }
            codePoint = Character.toCodePoint(first, text[utf16Offset + 1])
            charCount = 2
          }
          Character.isLowSurrogate(first) -> {
            throw IllegalArgumentException("Snapshot text contains an unpaired low surrogate")
          }
          else -> {
            codePoint = first.code
            charCount = 1
          }
        }

        byteOffset = Math.addExact(byteOffset, utf8Width(codePoint))
        utf16Offset += charCount
      }

      byteOffsets[count] = byteOffset
      utf16Offsets[count] = text.length
      count++
      require(byteOffset == expectedByteLength) {
        "Decoded UTF-8 byte length $byteOffset does not match requested range length $expectedByteLength"
      }
      boundaryCount = count
      totalByteLength = byteOffset
    }

    fun utf16IndexAt(byteOffset: Long): Int {
      require(byteOffset in 0L..totalByteLength.toLong()) {
        "UTF-8 byte offset is outside the decoded visual-line window"
      }
      val target = byteOffset.toInt()
      var low = 0
      var high = boundaryCount - 1
      while (low <= high) {
        val middle = (low + high) ushr 1
        when {
          byteOffsets[middle] < target -> low = middle + 1
          byteOffsets[middle] > target -> high = middle - 1
          else -> return utf16Offsets[middle]
        }
      }
      throw IllegalArgumentException("Text run boundary splits a UTF-8 scalar")
    }

    private fun utf8Width(codePoint: Int): Int = when {
      codePoint <= 0x7f -> 1
      codePoint <= 0x7ff -> 2
      codePoint <= 0xffff -> 3
      else -> 4
    }
  }

  public companion object {
    public const val DEFAULT_MAX_SOURCE_BYTES_PER_FRAME: Long = 4L * 1024L * 1024L
    public const val DEFAULT_MAX_SOURCE_BYTES_PER_VISUAL_LINE: Int = 64 * 1024
  }
}

/** Resolved paint style for one layout-provided syntax/semantic run identifier. */
public data class EditorDrawTextStyle(
  val fontSizePx: Float,
  val colorArgb: Int,
  val fontWeight: Int = 400,
  val letterSpacingPx: Float = 0f,
) {
  init {
    require(fontSizePx.isFinite() && fontSizePx > 0f)
    require(fontWeight in 1..1000)
    require(letterSpacingPx.isFinite())
  }
}

/** Maps the layout engine's opaque style identifier to an immutable draw style. */
public fun interface EditorTextStyleResolver {
  public fun resolve(styleId: String?, defaults: EditorDrawTextStyle): EditorDrawTextStyle
}

/** Geometry and paint configuration for one Compose viewport. */
public data class EditorDrawFrameStyle(
  val viewportWidthPx: Float,
  val viewportHeightPx: Float,
  val gutterWidthPx: Float,
  val backgroundArgb: Int,
  val gutterBackgroundArgb: Int,
  val lineNumberArgb: Int,
  val gutterFontSizePx: Float = 12f,
  val gutterHorizontalPaddingPx: Float = 6f,
  val gutterMarkerRadiusPx: Float = 4f,
  val gutterMarkerGapPx: Float = 3f,
  val showLineNumbers: Boolean = true,
  val defaultTextStyle: EditorDrawTextStyle,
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

/**
 * Immutable overlay inputs already mapped to viewport geometry by layout/viewport/decoration
 * owners. This class does not resolve document ranges into pixels.
 */
public class EditorDrawFrameOverlay(
  public val documentVersion: DocumentVersion,
  gutterMarkersByLogicalLine: Map<Long, List<EditorGutterMarker>> = emptyMap(),
  selectionBackgrounds: List<EditorDrawRect> = emptyList(),
  carets: List<EditorCaretGeometry> = emptyList(),
  decorations: List<EditorDecorationGeometry> = emptyList(),
  whitespaceMarks: List<EditorWhitespaceMark> = emptyList(),
  indentGuides: List<EditorDrawRect> = emptyList(),
  public val errorStripe: EditorErrorStripeGeometry? = null,
  inlineWidgets: List<EditorInlineWidgetGeometry> = emptyList(),
  public val generation: Long = 0L,
  public val documentId: DocumentId? = null,
) {
  public val gutterMarkersByLogicalLine: Map<Long, List<EditorGutterMarker>> =
    Collections.unmodifiableMap(
      gutterMarkersByLogicalLine.mapValues { (_, markers) ->
        Collections.unmodifiableList(ArrayList(markers))
      },
    )
  public val selectionBackgrounds: List<EditorDrawRect> = immutableCopy(selectionBackgrounds)
  public val carets: List<EditorCaretGeometry> = immutableCopy(carets)
  public val decorations: List<EditorDecorationGeometry> = immutableCopy(decorations)
  public val whitespaceMarks: List<EditorWhitespaceMark> = immutableCopy(whitespaceMarks)
  public val indentGuides: List<EditorDrawRect> = immutableCopy(indentGuides)
  public val inlineWidgets: List<EditorInlineWidgetGeometry> = immutableCopy(inlineWidgets)

  init {
    require(generation >= 0L)
    require(this.gutterMarkersByLogicalLine.size <= EditorDrawFrame.MAX_VISIBLE_LINES)
    require(this.gutterMarkersByLogicalLine.values.sumOf { it.size } <=
      EditorDrawFrame.MAX_GUTTER_MARKERS_PER_FRAME)
    require(this.selectionBackgrounds.size <= EditorDrawFrame.MAX_SELECTION_RECTS)
    require(this.carets.size <= EditorDrawFrame.MAX_CARETS)
    require(this.decorations.size <= EditorDrawFrame.MAX_DECORATIONS)
    require(this.whitespaceMarks.size <= EditorDrawFrame.MAX_WHITESPACE_MARKS)
    require(this.indentGuides.size <= EditorDrawFrame.MAX_INDENT_GUIDES)
    require(this.inlineWidgets.size <= EditorDrawFrame.MAX_INLINE_WIDGETS)
  }

  public companion object {
    public fun empty(documentId: DocumentId, documentVersion: DocumentVersion): EditorDrawFrameOverlay =
      EditorDrawFrameOverlay(documentVersion = documentVersion, documentId = documentId)
  }
}

private fun <T> immutableCopy(source: List<T>): List<T> =
  Collections.unmodifiableList(ArrayList(source))
