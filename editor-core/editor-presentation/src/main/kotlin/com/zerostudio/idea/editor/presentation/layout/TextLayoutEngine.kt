package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.layout.EditorHitTestResult
import com.zerostudio.idea.editor.api.layout.EditorLayoutConstraints
import com.zerostudio.idea.editor.api.layout.EditorLayoutEngine
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.TextRunLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.ceil

/**
 * Compose-backed viewport layout engine over an immutable document snapshot.
 *
 * The engine reads only the requested canonical UTF-8 byte range, one logical line at a time.
 * Every decoded read is bounded; long lines are segmented into grapheme-safe shaping windows.
 * Piece Tree ownership, snapshot leases and byte/UTF-16 conversion remain exclusively in the
 * DocumentSnapshot implementation.
 *
 * The viewport cache retains only text-free EditorLayoutSnapshot values. The existing bounded
 * EditorTextLayoutCache inside GlyphRunShaper may retain its explicitly budgeted shaping inputs.
 */
class TextLayoutEngine(
  private val textMeasurer: TextMeasurer,
  private val baseTextStyle: TextStyle,
  private val glyphRunShaper: GlyphRunShaper = GlyphRunShaper(),
  private val bidiResolver: BidiResolver = BidiResolver(),
  private val lineWrapEngine: LineWrapEngine = LineWrapEngine(),
  private val longLineSegmenter: LongLineLayoutSegmenter = LongLineLayoutSegmenter(),
  private val layoutSnapshotCache: LayoutSnapshotCache = LayoutSnapshotCache(),
  private val textHitTester: TextHitTester = TextHitTester(),
  private val wrappedFragmentSeamResolver: WrappedFragmentSeamResolver = WrappedFragmentSeamResolver(),
) : EditorLayoutEngine {
  // The cache key is version/range/constraints; bind this engine to one document identity.
  private val ownerDocumentId = AtomicReference<DocumentId?>(null)

  override suspend fun layout(
    snapshot: DocumentSnapshot,
    visibleRange: TextRange,
    constraints: EditorLayoutConstraints,
  ): EditorLayoutSnapshot {
    require(visibleRange.start.byteOffset >= 0L)
    require(visibleRange.end.byteOffset <= snapshot.byteLength) {
      "Visible layout range exceeds the snapshot byte length"
    }
    val owner = ownerDocumentId.updateAndGet { current -> current ?: snapshot.documentId }
    require(owner == snapshot.documentId) {
      "A TextLayoutEngine instance is scoped to one document"
    }
    val coroutineContext = currentCoroutineContext()
    coroutineContext.ensureActive()

    // Validate both endpoints against the live snapshot before consulting a text-free cache.
    // This preserves the snapshot lease contract even when the requested geometry is cached.
    val startCoordinate = snapshot.coordinateAt(
      visibleRange.start,
      TextCoordinateEncoding.UTF16,
    )
    val endCoordinate = snapshot.coordinateAt(
      visibleRange.end,
      TextCoordinateEncoding.UTF16,
    )
    layoutSnapshotCache.retainVersion(snapshot.version)
    layoutSnapshotCache.get(snapshot.version, visibleRange, constraints)?.let { return it }

    val emptyDocumentViewport = visibleRange.isEmpty && snapshot.byteLength == 0L &&
      snapshot.lineCount > 0L
    if ((visibleRange.isEmpty && !emptyDocumentViewport) ||
      constraints.widthPx == 0f || constraints.heightPx == 0f) {
      return emptySnapshot(snapshot, visibleRange).also {
        layoutSnapshotCache.put(it, constraints)
      }
    }

    val endIsTrailingEmptyLine = visibleRange.end.byteOffset == snapshot.byteLength &&
      endCoordinate.line == snapshot.lineCount - 1L
    val lastLogicalLine = if (
      endCoordinate.column == 0L &&
      endCoordinate.line > startCoordinate.line &&
      !endIsTrailingEmptyLine
    ) {
      endCoordinate.line - 1L
    } else {
      endCoordinate.line
    }

    val style = baseTextStyle.copy(
      fontSize = (constraints.fontSizePx / constraints.density).sp,
      lineHeight = (constraints.lineHeightPx / constraints.density).sp,
    )
    val rows = ArrayList<VisualLineLayout>()
    var logicalLine = startCoordinate.line
    var y = 0f
    var contentWidth = 0f
    var totalReadBytes = 0L
    var totalCaretStops = 0
    var stoppedAtViewport = false

    while (logicalLine <= lastLogicalLine && rows.size < MAX_VIEWPORT_VISUAL_LINES) {
      coroutineContext.ensureActive()
      if (y >= constraints.heightPx && rows.isNotEmpty()) {
        stoppedAtViewport = true
        break
      }

      val lineStart = snapshot.offsetAt(
        TextCoordinate(logicalLine, 0L, TextCoordinateEncoding.UTF16),
      ).byteOffset
      val lineEnd = if (logicalLine + 1L < snapshot.lineCount) {
        snapshot.offsetAt(
          TextCoordinate(logicalLine + 1L, 0L, TextCoordinateEncoding.UTF16),
        ).byteOffset
      } else {
        snapshot.byteLength
      }

      val readStart = maxOf(lineStart, visibleRange.start.byteOffset)
      val readEnd = minOf(lineEnd, visibleRange.end.byteOffset)
      val includeEmptyFinalLine = readEnd == readStart &&
        logicalLine == lastLogicalLine &&
        logicalLine == snapshot.lineCount - 1L &&
        visibleRange.end.byteOffset == snapshot.byteLength
      if (readEnd > readStart || includeEmptyFinalLine) {
        val requestedBytes = readEnd - readStart
        require(requestedBytes <= MAX_LINE_READ_BYTES.toLong()) {
          "A visible logical-line window exceeds the bounded read budget; request a narrower viewport"
        }
        totalReadBytes = Math.addExact(totalReadBytes, requestedBytes)
        require(totalReadBytes <= MAX_VIEWPORT_READ_BYTES.toLong()) {
          "Viewport source window exceeds the aggregate bounded read budget"
        }

        val requestedRange = TextRange(TextOffset(readStart), TextOffset(readEnd))
        val chunk = snapshot.readBounded(
          requestedRange,
          requestedBytes.toInt().coerceAtLeast(1),
        )
        require(chunk.isComplete && chunk.range == requestedRange) {
          "DocumentSnapshot returned an incomplete viewport line; narrow the visible byte range"
        }

        val chunkStartColumn = snapshot.coordinateAt(
          chunk.range.start,
          TextCoordinateEncoding.UTF16,
        ).column
        val lineText = stripTrailingLineSeparator(chunk.text)
        val sourceEndColumn = Math.addExact(chunkStartColumn, lineText.length.toLong())
        val segments = if (lineText.isEmpty()) {
          emptyList()
        } else {
          longLineSegmenter.segment(chunkStartColumn, lineText)
        }

        if (segments.isEmpty()) {
          require(totalCaretStops < MAX_VIEWPORT_CARET_STOPS) {
            "Viewport caret-stop geometry exceeds the configured budget"
          }
          val start = snapshot.offsetAt(
            TextCoordinate(logicalLine, chunkStartColumn, TextCoordinateEncoding.UTF16),
          )
          val end = snapshot.offsetAt(
            TextCoordinate(logicalLine, sourceEndColumn, TextCoordinateEncoding.UTF16),
          )
          val bottom = y + constraints.lineHeightPx
          rows += VisualLineLayout(
            logicalLine = logicalLine,
            fragmentIndex = 0,
            documentRange = TextRange(start, end),
            topPx = y,
            bottomPx = bottom,
            baselinePx = y + constraints.lineHeightPx * EMPTY_LINE_BASELINE_FRACTION,
            caretStops = listOf(
              TextCaretStopLayout(
                offset = start,
                xPx = -constraints.horizontalScrollPx,
                affinity = HitTestAffinity.AFTER,
              ),
            ),
          )
          totalCaretStops++
          y = bottom
        } else {
          var fragmentIndex = 0
          val logicalLineTopPx = y
          val noWrapPositioner = if (constraints.wordWrap) null else NoWrapFragmentPositioner()
          val firstLogicalLineRow = rows.size
          var expectedWrappedStartUtf16 = chunkStartColumn
          for (baseSegment in segments) {
            coroutineContext.ensureActive()
            if (rows.size >= MAX_VIEWPORT_VISUAL_LINES ||
              (constraints.wordWrap && y >= constraints.heightPx)) {
              stoppedAtViewport = true
              break
            }
            if (constraints.wordWrap && expectedWrappedStartUtf16 >= baseSegment.coreEndUtf16) {
              continue
            }
            // Wrapped paragraphs restart only at the last fully emitted Compose visual-row
            // boundary. Fixed context overlap is deliberately removed from the shaping input:
            // otherwise each segment can choose a different wrap phase and duplicate/skip rows.
            val segment = if (constraints.wordWrap) {
              LongLineLayoutSegment(
                index = baseSegment.index,
                contextStartUtf16 = expectedWrappedStartUtf16,
                coreStartUtf16 = expectedWrappedStartUtf16,
                coreEndUtf16 = baseSegment.coreEndUtf16,
                contextEndUtf16 = baseSegment.contextEndUtf16,
              )
            } else {
              baseSegment
            }
            val segmentText = longLineSegmenter.slice(lineText, chunkStartColumn, segment)
            val segmentRows = layoutSegment(
              snapshot = snapshot,
              logicalLine = logicalLine,
              segment = segment,
              segmentText = segmentText,
              style = style,
              constraints = constraints,
              topOffsetPx = if (constraints.wordWrap) y else logicalLineTopPx,
              firstFragmentIndex = fragmentIndex,
              noWrapPositioner = noWrapPositioner,
              logicalLineEndUtf16 = sourceEndColumn,
            )
            val segmentCaretStops = segmentRows.fold(0) { count, row ->
              Math.addExact(count, row.caretStops.size)
            }
            require(segmentCaretStops <= MAX_VIEWPORT_CARET_STOPS - totalCaretStops) {
              "Viewport caret-stop geometry exceeds the configured budget"
            }
            totalCaretStops = Math.addExact(totalCaretStops, segmentCaretStops)
            for (row in segmentRows) {
              if (rows.size >= MAX_VIEWPORT_VISUAL_LINES ||
                (constraints.wordWrap && y >= constraints.heightPx && rows.isNotEmpty())) {
                stoppedAtViewport = true
                break
              }
              rows += row
              if (constraints.wordWrap) {
                y = maxOf(y, row.bottomPx)
                contentWidth = maxOf(
                  contentWidth,
                  row.runs.maxOfOrNull { maxOf(it.xStartPx, it.xEndPx) } ?: 0f,
                )
              }
              fragmentIndex++
            }
            if (constraints.wordWrap && segmentRows.isNotEmpty()) {
              expectedWrappedStartUtf16 = snapshot.coordinateAt(
                segmentRows.last().documentRange.end,
                TextCoordinateEncoding.UTF16,
              ).column
            }
            if (stoppedAtViewport) break
          }
          if (!constraints.wordWrap && rows.size > firstLogicalLineRow) {
            val positioner = checkNotNull(noWrapPositioner)
            val normalizationOffsetPx = positioner.normalizationOffsetPx
            for (rowIndex in firstLogicalLineRow until rows.size) {
              rows[rowIndex] = rows[rowIndex].translatedHorizontally(normalizationOffsetPx)
            }
            contentWidth = maxOf(contentWidth, positioner.contentWidthPx)
            y = maxOf(
              y,
              rows.subList(firstLogicalLineRow, rows.size).maxOf { it.bottomPx },
            )
          }
        }
      }

      if (stoppedAtViewport) break
      logicalLine = Math.addExact(logicalLine, 1L)
    }

    val hasMoreBelow = stoppedAtViewport ||
      logicalLine <= lastLogicalLine ||
      visibleRange.end.byteOffset < snapshot.byteLength
    val result = EditorLayoutSnapshot(
      documentVersion = snapshot.version,
      visibleRange = visibleRange,
      visualLines = rows.toList(),
      contentWidthPx = maxOf(contentWidth, constraints.widthPx),
      contentHeightPx = minOf(y, constraints.heightPx),
      hasMoreAbove = visibleRange.start.byteOffset > 0L,
      hasMoreBelow = hasMoreBelow,
    )
    layoutSnapshotCache.put(result, constraints)
    return result
  }

  private suspend fun layoutSegment(
    snapshot: DocumentSnapshot,
    logicalLine: Long,
    segment: LongLineLayoutSegment,
    segmentText: String,
    style: TextStyle,
    constraints: EditorLayoutConstraints,
    topOffsetPx: Float,
    firstFragmentIndex: Int,
    noWrapPositioner: NoWrapFragmentPositioner?,
    logicalLineEndUtf16: Long,
  ): List<VisualLineLayout> {
    val contextStart = segment.contextStartUtf16
    val coreStart = segment.coreStartUtf16
    val coreEnd = segment.coreEndUtf16
    val maxWidth = maxOf(1f, constraints.widthPx)
    val layout: TextLayoutResult

    if (!constraints.wordWrap) {
      val shaped = glyphRunShaper.shape(
        textMeasurer = textMeasurer,
        text = segmentText,
        style = style,
        maxWidthPx = maxWidth,
        windowStartUtf16 = contextStart,
      )
      layout = shaped.layoutResult
      val start = snapshot.offsetAt(
        TextCoordinate(logicalLine, coreStart, TextCoordinateEncoding.UTF16),
      )
      val end = snapshot.offsetAt(
        TextCoordinate(logicalLine, coreEnd, TextCoordinateEncoding.UTF16),
      )
      val baseline = topOffsetPx + layout.getLineBaseline(0)
      val paragraphOrigin = when (shaped.bidi.paragraphDirection) {
        BidiRunDirection.LTR -> layout.getLineLeft(0)
        BidiRunDirection.RTL -> layout.getLineRight(0)
      }
      val coreStartX = paragraphOrigin + layout.getHorizontalPosition(
        segment.coreStartInContext,
        true,
      )
      val coreEndX = paragraphOrigin + layout.getHorizontalPosition(
        segment.coreEndInContext,
        true,
      )
      val fragmentPositioner = checkNotNull(noWrapPositioner) {
        "No-wrap segment geometry requires a logical-line fragment positioner"
      }
      val fragmentTranslationPx = fragmentPositioner.place(coreStartX, coreEndX)
      val caretStops = buildCaretStops(
        snapshot = snapshot,
        logicalLine = logicalLine,
        text = segmentText,
        layout = layout,
        visualLineIndex = 0,
        windowStartUtf16 = contextStart,
        rangeStartUtf16 = coreStart,
        rangeEndUtf16 = coreEnd,
        horizontalScrollPx = constraints.horizontalScrollPx,
        horizontalOffsetPx = fragmentTranslationPx,
      )
      val runs = shaped.bidi.logicalRuns
        .filter { it.startUtf16 < coreEnd && it.endUtf16 > coreStart }
        .map { run ->
          val runStart = maxOf(run.startUtf16, coreStart)
          val runEnd = minOf(run.endUtf16, coreEnd)
          val runStartInContext = (runStart - contextStart).toInt()
          val runEndInContext = (runEnd - contextStart).toInt()
          val usePrimaryDirection = run.direction == shaped.bidi.paragraphDirection
          val runStartX = paragraphOrigin + layout.getHorizontalPosition(
            runStartInContext,
            usePrimaryDirection,
          )
          val runEndX = paragraphOrigin + layout.getHorizontalPosition(
            runEndInContext,
            usePrimaryDirection,
          )
          fragmentPositioner.includeVisualExtent(
            minOf(runStartX, runEndX) + fragmentTranslationPx,
            maxOf(runStartX, runEndX) + fragmentTranslationPx,
          )
          val byteStart = snapshot.offsetAt(
            TextCoordinate(logicalLine, runStart, TextCoordinateEncoding.UTF16),
          )
          val byteEnd = snapshot.offsetAt(
            TextCoordinate(logicalLine, runEnd, TextCoordinateEncoding.UTF16),
          )
          TextRunLayout(
            range = TextRange(byteStart, byteEnd),
            xStartPx = runStartX + fragmentTranslationPx - constraints.horizontalScrollPx,
            xEndPx = runEndX + fragmentTranslationPx - constraints.horizontalScrollPx,
            baselinePx = baseline,
          )
        }
      val top = topOffsetPx + layout.getLineTop(0)
      val bottom = maxOf(
        topOffsetPx + layout.getLineBottom(0),
        topOffsetPx + constraints.lineHeightPx,
      )
      return listOf(
        VisualLineLayout(
          logicalLine = logicalLine,
          fragmentIndex = firstFragmentIndex,
          documentRange = TextRange(start, end),
          topPx = top,
          bottomPx = bottom,
          baselinePx = baseline,
          runs = runs,
          caretStops = caretStops,
        ),
      )
    }

    layout = textMeasurer.measure(
      text = AnnotatedString(segmentText),
      style = style,
      overflow = TextOverflow.Clip,
      softWrap = true,
      maxLines = MAX_SEGMENT_VISUAL_LINES,
      constraints = Constraints(
        maxWidth = ceil(maxWidth).toInt().coerceAtLeast(1),
      ),
    )
    val wrapped = lineWrapEngine.resolve(
      text = segmentText,
      layout = layout,
      windowStartUtf16 = contextStart,
    )
    val seam = wrappedFragmentSeamResolver.resolve(
      rows = wrapped,
      expectedStartUtf16 = contextStart,
      coreEndUtf16 = coreEnd,
      contextEndUtf16 = segment.contextEndUtf16,
      logicalLineEndUtf16 = logicalLineEndUtf16,
    )
    val result = ArrayList<VisualLineLayout>(seam.rows.size)
    for (line in seam.rows) {
      val startColumn = line.startUtf16
      val endColumn = line.endUtf16
      val byteStart = snapshot.offsetAt(
        TextCoordinate(logicalLine, startColumn, TextCoordinateEncoding.UTF16),
      )
      val byteEnd = snapshot.offsetAt(
        TextCoordinate(logicalLine, endColumn, TextCoordinateEncoding.UTF16),
      )
      val top = topOffsetPx + line.topPx
      val bottom = topOffsetPx + line.bottomPx
      val caretStops = buildCaretStops(
        snapshot = snapshot,
        logicalLine = logicalLine,
        text = segmentText,
        layout = layout,
        visualLineIndex = line.index,
        windowStartUtf16 = contextStart,
        rangeStartUtf16 = line.startUtf16,
        rangeEndUtf16 = line.endUtf16,
        horizontalScrollPx = constraints.horizontalScrollPx,
      )
      val bidiRuns = if (layout.lineCount == 1) {
        bidiResolver.resolve(segmentText, layout, contextStart).logicalRuns.map { run ->
          val runStart = maxOf(run.startUtf16, coreStart)
          val runEnd = minOf(run.endUtf16, coreEnd)
          if (runStart >= runEnd) null else {
            val runByteStart = snapshot.offsetAt(
              TextCoordinate(logicalLine, runStart, TextCoordinateEncoding.UTF16),
            )
            val runByteEnd = snapshot.offsetAt(
              TextCoordinate(logicalLine, runEnd, TextCoordinateEncoding.UTF16),
            )
            val rtl = run.direction == BidiRunDirection.RTL
            TextRunLayout(
              range = TextRange(runByteStart, runByteEnd),
              xStartPx = (if (rtl) run.rightPx else run.leftPx) - constraints.horizontalScrollPx,
              xEndPx = (if (rtl) run.leftPx else run.rightPx) - constraints.horizontalScrollPx,
              baselinePx = topOffsetPx + line.baselinePx,
            )
          }
        }.filterNotNull()
      } else {
        listOf(
          TextRunLayout(
            range = TextRange(byteStart, byteEnd),
            xStartPx = line.leftPx - constraints.horizontalScrollPx,
            xEndPx = line.rightPx - constraints.horizontalScrollPx,
            baselinePx = topOffsetPx + line.baselinePx,
          ),
        )
      }
      result += VisualLineLayout(
        logicalLine = logicalLine,
        fragmentIndex = firstFragmentIndex + result.size,
        documentRange = TextRange(byteStart, byteEnd),
        topPx = top,
        bottomPx = bottom,
        baselinePx = topOffsetPx + line.baselinePx,
        runs = bidiRuns,
        caretStops = caretStops,
      )
    }
    return result
  }

  private fun VisualLineLayout.translatedHorizontally(offsetPx: Float): VisualLineLayout {
    require(offsetPx.isFinite())
    if (offsetPx == 0f) return this
    return copy(
      runs = runs.map { run ->
        run.copy(
          xStartPx = run.xStartPx + offsetPx,
          xEndPx = run.xEndPx + offsetPx,
        )
      },
      caretStops = caretStops.map { stop ->
        stop.copy(xPx = stop.xPx + offsetPx)
      },
    )
  }

  override fun hitTest(
    layout: EditorLayoutSnapshot,
    xPx: Float,
    yPx: Float,
  ): EditorHitTestResult? = textHitTester.hitTest(layout, xPx, yPx)

  override fun horizontalPosition(
    layout: EditorLayoutSnapshot,
    offset: TextOffset,
  ): Float? = textHitTester.horizontalPosition(layout, offset)

  override fun verticalPosition(
    layout: EditorLayoutSnapshot,
    offset: TextOffset,
  ): Float? = layout.visualLines.firstOrNull { line ->
    offset.byteOffset in line.documentRange.start.byteOffset..line.documentRange.end.byteOffset
  }?.baselinePx

  /**
   * Materializes caret geometry only at grapheme boundaries in the current bounded segment.
   * Compose supplies both adjacent-run caret positions at BiDi boundaries; those positions
   * are retained separately when they differ, while ordinary boundaries are stored once.
   */
  private suspend fun buildCaretStops(
    snapshot: DocumentSnapshot,
    logicalLine: Long,
    text: String,
    layout: TextLayoutResult,
    visualLineIndex: Int,
    windowStartUtf16: Long,
    rangeStartUtf16: Long,
    rangeEndUtf16: Long,
    horizontalScrollPx: Float,
    horizontalOffsetPx: Float = 0f,
  ): List<TextCaretStopLayout> {
    require(rangeStartUtf16 <= rangeEndUtf16)
    val graphemes = GraphemeLayoutIndex(windowStartUtf16, text)
    val paragraphDirection = layout.getParagraphDirection(visualLineIndex).toEditorDirection()
    val origin = when (paragraphDirection) {
      BidiRunDirection.LTR -> layout.getLineLeft(visualLineIndex)
      BidiRunDirection.RTL -> layout.getLineRight(visualLineIndex)
    }
    val result = ArrayList<TextCaretStopLayout>()
    for (absoluteOffset in graphemes.boundaryOffsets()) {
      if (absoluteOffset !in rangeStartUtf16..rangeEndUtf16) continue
      val localOffset = (absoluteOffset - windowStartUtf16).toInt()
      val documentOffset = snapshot.offsetAt(
        TextCoordinate(logicalLine, absoluteOffset, TextCoordinateEncoding.UTF16),
      )
      if (text.isEmpty()) {
        result += TextCaretStopLayout(
          offset = documentOffset,
          xPx = origin + horizontalOffsetPx - horizontalScrollPx,
          affinity = HitTestAffinity.AFTER,
        )
        continue
      }

      val beforeDirection = if (localOffset > 0) {
        layout.getBidiRunDirection(previousCodePointStart(text, localOffset)).toEditorDirection()
      } else {
        paragraphDirection
      }
      val afterDirection = if (localOffset < text.length) {
        layout.getBidiRunDirection(localOffset).toEditorDirection()
      } else {
        paragraphDirection
      }
      val beforeX = if (localOffset > 0) {
        origin + layout.getHorizontalPosition(
          localOffset,
          beforeDirection == paragraphDirection,
        ) + horizontalOffsetPx - horizontalScrollPx
      } else {
        null
      }
      val afterX = if (localOffset < text.length) {
        origin + layout.getHorizontalPosition(
          localOffset,
          afterDirection == paragraphDirection,
        ) + horizontalOffsetPx - horizontalScrollPx
      } else {
        null
      }

      when {
        beforeX == null && afterX != null -> result += TextCaretStopLayout(
          documentOffset, afterX, HitTestAffinity.AFTER,
        )
        afterX == null && beforeX != null -> result += TextCaretStopLayout(
          documentOffset, beforeX, HitTestAffinity.BEFORE,
        )
        beforeX != null && afterX != null &&
          kotlin.math.abs(beforeX - afterX) <= CARET_POSITION_EPSILON_PX ->
          result += TextCaretStopLayout(documentOffset, afterX, HitTestAffinity.AFTER)
        beforeX != null && afterX != null -> {
          result += TextCaretStopLayout(documentOffset, beforeX, HitTestAffinity.BEFORE)
          result += TextCaretStopLayout(documentOffset, afterX, HitTestAffinity.AFTER)
        }
      }
    }
    return result
  }

  private fun previousCodePointStart(text: String, utf16Offset: Int): Int =
    if (utf16Offset >= 2 && Character.isLowSurrogate(text[utf16Offset - 1]) &&
      Character.isHighSurrogate(text[utf16Offset - 2])) {
      utf16Offset - 2
    } else {
      utf16Offset - 1
    }

  private fun ResolvedTextDirection.toEditorDirection(): BidiRunDirection =
    when (this) {
      ResolvedTextDirection.Ltr -> BidiRunDirection.LTR
      ResolvedTextDirection.Rtl -> BidiRunDirection.RTL
    }

  private fun emptySnapshot(
    snapshot: DocumentSnapshot,
    visibleRange: TextRange,
  ) = EditorLayoutSnapshot(
    documentVersion = snapshot.version,
    visibleRange = visibleRange,
    visualLines = emptyList(),
    contentWidthPx = 0f,
    contentHeightPx = 0f,
    hasMoreAbove = visibleRange.start.byteOffset > 0L,
    hasMoreBelow = visibleRange.end.byteOffset < snapshot.byteLength,
  )

  private fun stripTrailingLineSeparator(text: String): String = when {
    text.endsWith("\r\n") -> text.dropLast(2)
    text.endsWith("\n") || text.endsWith("\r") ||
      text.endsWith("\u2028") || text.endsWith("\u2029") -> text.dropLast(1)
    else -> text
  }

  companion object {
    const val MAX_LINE_READ_BYTES = 1024 * 1024
    const val MAX_VIEWPORT_READ_BYTES = 4 * 1024 * 1024
    const val MAX_VIEWPORT_VISUAL_LINES = 8 * 1024
    const val MAX_VIEWPORT_CARET_STOPS = 64 * 1024
    const val MAX_SEGMENT_VISUAL_LINES = 4096
    private const val EMPTY_LINE_BASELINE_FRACTION = 0.8f
    private const val CARET_POSITION_EPSILON_PX = 0.01f
  }
}
