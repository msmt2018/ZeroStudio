package com.zerostudio.idea.editor.presentation.layout

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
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
        val displayColumnAtChunkStart = if (
          '\t' in lineText && chunkStartColumn > 0L
        ) {
          val prefixBytes = readStart - lineStart
          require(prefixBytes <= MAX_LINE_READ_BYTES.toLong()) {
            "A mid-line tab layout requires a bounded display-column prefix; request a line-start window"
          }
          totalReadBytes = Math.addExact(totalReadBytes, prefixBytes)
          require(totalReadBytes <= MAX_VIEWPORT_READ_BYTES.toLong()) {
            "Viewport source window exceeds the aggregate bounded read budget"
          }
          val prefixRange = TextRange(TextOffset(lineStart), TextOffset(readStart))
          val prefixChunk = snapshot.readBounded(prefixRange, prefixBytes.toInt())
          require(prefixChunk.isComplete && prefixChunk.range == prefixRange) {
            "DocumentSnapshot returned an incomplete tab display-column prefix"
          }
          resolveDisplayColumnCarry(
            sourceText = stripTrailingLineSeparator(prefixChunk.text),
            style = style,
            tabWidth = constraints.tabWidth,
          )
        } else {
          0
        }
        val sourceEndColumn = Math.addExact(chunkStartColumn, lineText.length.toLong())
        // Tab expansion can increase a source window by up to tabWidth UTF-16
        // spaces per source unit. Reduce the source segment budget before shaping
        // so even a tab-dense segment remains inside GlyphRunShaper's 16 Ki limit.
        val activeLongLineSegmenter = if ('\t' in lineText) {
          val tabSafeBudget = minOf(
            longLineSegmenter.maxSegmentUtf16Units,
            (GlyphRunShaper.MAX_TEXT_UNITS / constraints.tabWidth).coerceAtLeast(2),
          )
          val tabSafeContext = minOf(
            longLineSegmenter.contextUtf16Units,
            (tabSafeBudget - 1) / 2,
          )
          LongLineLayoutSegmenter(
            maxSegmentUtf16Units = tabSafeBudget,
            contextUtf16Units = tabSafeContext,
          )
        } else {
          longLineSegmenter
        }
        val segments = if (lineText.isEmpty()) {
          emptyList()
        } else {
          activeLongLineSegmenter.segment(chunkStartColumn, lineText)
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
          val segmentInitialDisplayColumns = if (!constraints.wordWrap && '\t' in lineText) {
            resolveSegmentInitialDisplayColumns(
              sourceText = lineText,
              sourceWindowStartUtf16 = chunkStartColumn,
              segments = segments,
              style = style,
              tabWidth = constraints.tabWidth,
              initialDisplayColumn = displayColumnAtChunkStart,
            )
          } else {
            emptyMap()
          }
          var expectedWrappedStartUtf16 = chunkStartColumn
          var wrappedDisplayColumn = displayColumnAtChunkStart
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
            val segmentText = activeLongLineSegmenter.slice(lineText, chunkStartColumn, segment)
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
              initialDisplayColumn = if (constraints.wordWrap && '\t' in lineText) wrappedDisplayColumn else segmentInitialDisplayColumns[baseSegment.index] ?: 0,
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
              val previousWrappedStartUtf16 = expectedWrappedStartUtf16
              expectedWrappedStartUtf16 = snapshot.coordinateAt(
                segmentRows.last().documentRange.end,
                TextCoordinateEncoding.UTF16,
              ).column
              if ('\t' in lineText) {
                val consumedStart = (previousWrappedStartUtf16 - chunkStartColumn).toInt()
                val consumedEnd = (expectedWrappedStartUtf16 - chunkStartColumn).toInt()
                require(consumedStart in 0..consumedEnd && consumedEnd <= lineText.length)
                wrappedDisplayColumn = resolveDisplayColumnCarry(
                  sourceText = lineText.substring(consumedStart, consumedEnd),
                  style = style,
                  tabWidth = constraints.tabWidth,
                  initialDisplayColumn = wrappedDisplayColumn,
                )
              }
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
      documentId = snapshot.documentId,
      visualLines = rows.toList(),
      contentWidthPx = maxOf(contentWidth, constraints.widthPx),
      contentHeightPx = minOf(y, constraints.heightPx),
      hasMoreAbove = visibleRange.start.byteOffset > 0L,
      hasMoreBelow = hasMoreBelow,
      documentId = snapshot.documentId,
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
    initialDisplayColumn: Int,
  ): List<VisualLineLayout> {
    val contextStart = segment.contextStartUtf16
    val coreStart = segment.coreStartUtf16
    val coreEnd = segment.coreEndUtf16
    val maxWidth = maxOf(1f, constraints.widthPx)
    val layout: TextLayoutResult

    if (!constraints.wordWrap) {
      // Expand tabs only inside this bounded source segment. Compose shapes the
      // expanded paragraph once; source/document coordinates are restored through
      // the reversible mapping before any public geometry is emitted.
      val tabExpansionMap = if ('\t' in segmentText) {
        val displayColumns = MeasuredDisplayColumnResolver(
          tabStopCalculator = TabStopCalculator(constraints.tabWidth),
        ).resolve(
          text = segmentText,
          textMeasurer = textMeasurer,
          style = style,
          initialDisplayColumn = initialDisplayColumn,
        )
        TabExpansionMap.create(
          sourceText = segmentText,
          spacesByTabOffset = displayColumns.tabExpansions(),
        )
      } else {
        null
      }
      val shapedText = tabExpansionMap?.expandedText ?: segmentText
      val shaped = glyphRunShaper.shape(
        textMeasurer = textMeasurer,
        text = shapedText,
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
      val sourceCoreStartInContext = segment.coreStartInContext
      val sourceCoreEndInContext = segment.coreEndInContext
      val expandedCoreStartInContext = tabExpansionMap?.toExpandedOffset(
        sourceCoreStartInContext,
      ) ?: sourceCoreStartInContext
      val expandedCoreEndInContext = tabExpansionMap?.toExpandedOffset(
        sourceCoreEndInContext,
      ) ?: sourceCoreEndInContext
      val expandedCoreStart = Math.addExact(contextStart, expandedCoreStartInContext.toLong())
      val expandedCoreEnd = Math.addExact(contextStart, expandedCoreEndInContext.toLong())
      val coreStartX = paragraphOrigin + layout.getHorizontalPosition(
        expandedCoreStartInContext,
        true,
      )
      val coreEndX = paragraphOrigin + layout.getHorizontalPosition(
        expandedCoreEndInContext,
        true,
      )
      val fragmentPositioner = checkNotNull(noWrapPositioner) {
        "No-wrap segment geometry requires a logical-line fragment positioner"
      }
      val fragmentTranslationPx = fragmentPositioner.place(coreStartX, coreEndX)
      val caretStops = buildCaretStops(
        snapshot = snapshot,
        logicalLine = logicalLine,
        text = shapedText,
        layout = layout,
        visualLineIndex = 0,
        windowStartUtf16 = contextStart,
        rangeStartUtf16 = coreStart,
        rangeEndUtf16 = coreEnd,
        horizontalScrollPx = constraints.horizontalScrollPx,
        horizontalOffsetPx = fragmentTranslationPx,
        tabExpansionMap = tabExpansionMap,
      )
      val runs = shaped.bidi.logicalRuns
        .filter { it.startUtf16 < expandedCoreEnd && it.endUtf16 > expandedCoreStart }
        .mapNotNull { run ->
          val expandedRunStart = maxOf(run.startUtf16, expandedCoreStart)
          val expandedRunEnd = minOf(run.endUtf16, expandedCoreEnd)
          val expandedRunStartLocal = (expandedRunStart - contextStart).toInt()
          val expandedRunEndLocal = (expandedRunEnd - contextStart).toInt()
          val runStart = contextStart + (
            tabExpansionMap?.toSourceOffset(
              expandedRunStartLocal,
              HitTestAffinity.BEFORE,
            ) ?: expandedRunStartLocal
          )
          val runEnd = contextStart + (
            tabExpansionMap?.toSourceOffset(
              expandedRunEndLocal,
              HitTestAffinity.AFTER,
            ) ?: expandedRunEndLocal
          )
          val sourceRunStart = maxOf(runStart, coreStart)
          val sourceRunEnd = minOf(runEnd, coreEnd)
          if (sourceRunStart >= sourceRunEnd) {
            null
          } else {
            val usePrimaryDirection = run.direction == shaped.bidi.paragraphDirection
            val runStartX = paragraphOrigin + layout.getHorizontalPosition(
              expandedRunStartLocal,
              usePrimaryDirection,
            )
            val runEndX = paragraphOrigin + layout.getHorizontalPosition(
              expandedRunEndLocal,
              usePrimaryDirection,
            )
            fragmentPositioner.includeVisualExtent(
              minOf(runStartX, runEndX) + fragmentTranslationPx,
              maxOf(runStartX, runEndX) + fragmentTranslationPx,
            )
            val byteStart = snapshot.offsetAt(
              TextCoordinate(logicalLine, sourceRunStart, TextCoordinateEncoding.UTF16),
            )
            val byteEnd = snapshot.offsetAt(
              TextCoordinate(logicalLine, sourceRunEnd, TextCoordinateEncoding.UTF16),
            )
            TextRunLayout(
              range = TextRange(byteStart, byteEnd),
              xStartPx = runStartX + fragmentTranslationPx - constraints.horizontalScrollPx,
              xEndPx = runEndX + fragmentTranslationPx - constraints.horizontalScrollPx,
              baselinePx = baseline,
            )
          }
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

    val tabExpansionMap = if ('\t' in segmentText) {
      val measuredColumns = MeasuredDisplayColumnResolver(
        tabStopCalculator = TabStopCalculator(constraints.tabWidth),
      ).resolve(
        text = segmentText,
        textMeasurer = textMeasurer,
        style = style,
        initialDisplayColumn = initialDisplayColumn,
      )
      TabExpansionMap.create(
        sourceText = segmentText,
        spacesByTabOffset = measuredColumns.tabExpansions(),
      )
    } else null
    val shapedText = tabExpansionMap?.expandedText ?: segmentText
    layout = textMeasurer.measure(
      text = AnnotatedString(shapedText),
      style = style,
      overflow = TextOverflow.Clip,
      softWrap = true,
      maxLines = MAX_SEGMENT_VISUAL_LINES,
      constraints = Constraints(
        maxWidth = ceil(maxWidth).toInt().coerceAtLeast(1),
      ),
    )
    val expandedCoreEnd = Math.addExact(
      contextStart,
      (tabExpansionMap?.toExpandedOffset((coreEnd - contextStart).toInt())
        ?: (coreEnd - contextStart).toInt()).toLong(),
    )
    val expandedContextEnd = Math.addExact(contextStart, shapedText.length.toLong())
    val expandedLogicalLineEnd = if (segment.contextEndUtf16 == logicalLineEndUtf16) {
      expandedContextEnd
    } else Math.addExact(expandedContextEnd, 1L)
    val wrapped = lineWrapEngine.resolve(shapedText, layout, contextStart)
    val seam = wrappedFragmentSeamResolver.resolve(
      rows = wrapped,
      expectedStartUtf16 = contextStart,
      coreEndUtf16 = expandedCoreEnd,
      contextEndUtf16 = expandedContextEnd,
      logicalLineEndUtf16 = expandedLogicalLineEnd,
    )
    val sourceOwnedRows = seam.rows.map { expandedRow ->
      val expandedStartLocal = (expandedRow.startUtf16 - contextStart).toInt()
      val expandedEndLocal = (expandedRow.endUtf16 - contextStart).toInt()
      val sourceStartLocal = tabExpansionMap?.toSourceOffset(expandedStartLocal, HitTestAffinity.BEFORE)
        ?: expandedStartLocal
      val sourceEndLocal = tabExpansionMap?.toSourceOffset(expandedEndLocal, HitTestAffinity.AFTER)
        ?: expandedEndLocal
      if (tabExpansionMap != null) {
        require(
          tabExpansionMap.toSourceOffset(expandedStartLocal, HitTestAffinity.BEFORE) ==
            tabExpansionMap.toSourceOffset(expandedStartLocal, HitTestAffinity.AFTER) &&
          tabExpansionMap.toSourceOffset(expandedEndLocal, HitTestAffinity.BEFORE) ==
            tabExpansionMap.toSourceOffset(expandedEndLocal, HitTestAffinity.AFTER)
        ) { "A source tab cannot be split across wrapped visual rows" }
      }
      expandedRow.copy(
        startUtf16 = contextStart + sourceStartLocal,
        endUtf16 = contextStart + sourceEndLocal,
      )
    }
    val result = ArrayList<VisualLineLayout>(sourceOwnedRows.size)
    for ((rowIndex, line) in sourceOwnedRows.withIndex()) {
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
        text = shapedText,
        layout = layout,
        visualLineIndex = line.index,
        windowStartUtf16 = contextStart,
        rangeStartUtf16 = line.startUtf16,
        rangeEndUtf16 = line.endUtf16,
        horizontalScrollPx = constraints.horizontalScrollPx,
        tabExpansionMap = tabExpansionMap,
      )
      val bidiRuns = if (layout.lineCount == 1) {
        bidiResolver.resolve(shapedText, layout, contextStart).logicalRuns.map { run ->
          val runStartLocal = (run.startUtf16 - contextStart).toInt()
          val runEndLocal = (run.endUtf16 - contextStart).toInt()
          val runStart = contextStart + (tabExpansionMap?.toSourceOffset(runStartLocal, HitTestAffinity.BEFORE) ?: runStartLocal)
          val runEnd = contextStart + (tabExpansionMap?.toSourceOffset(runEndLocal, HitTestAffinity.AFTER) ?: runEndLocal)
          val ownedRunStart = maxOf(runStart, coreStart)
          val ownedRunEnd = minOf(runEnd, coreEnd)
          if (ownedRunStart >= ownedRunEnd) null else {
            val runByteStart = snapshot.offsetAt(
              TextCoordinate(logicalLine, ownedRunStart, TextCoordinateEncoding.UTF16),
            )
            val runByteEnd = snapshot.offsetAt(
              TextCoordinate(logicalLine, ownedRunEnd, TextCoordinateEncoding.UTF16),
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

  /**
   * Measures the source prefix preceding a mid-line viewport window. The prefix is
   * streamed through bounded Compose measurements and is never shaped as one paragraph.
   */
  private fun resolveDisplayColumnCarry(
    sourceText: String,
    style: TextStyle,
    tabWidth: Int,
    initialDisplayColumn: Int = 0,
  ): Int {
    require(initialDisplayColumn >= 0)
    if (sourceText.isEmpty()) return initialDisplayColumn
    val graphemes = GraphemeLayoutIndex(0L, sourceText)
    val resolver = MeasuredDisplayColumnResolver(
      tabStopCalculator = TabStopCalculator(tabWidth),
    )
    var measuredEnd = 0
    var displayColumn = initialDisplayColumn
    while (measuredEnd < sourceText.length) {
      val desiredEnd = minOf(
        sourceText.length,
        measuredEnd + MeasuredDisplayColumnResolver.MAX_MEASURE_UTF16_UNITS,
      )
      var chunkEnd = graphemes.floorBoundary(desiredEnd.toLong()).toInt()
      if (chunkEnd <= measuredEnd) {
        chunkEnd = graphemes.nextBoundary(measuredEnd.toLong()).toInt()
      }
      require(chunkEnd > measuredEnd && chunkEnd - measuredEnd <=
        MeasuredDisplayColumnResolver.MAX_MEASURE_UTF16_UNITS) {
        "A grapheme cluster exceeds the bounded tab display-column measurement window"
      }
      val chunk = sourceText.substring(measuredEnd, chunkEnd)
      val measured = resolver.resolve(
        text = chunk,
        textMeasurer = textMeasurer,
        style = style,
        initialDisplayColumn = displayColumn,
      )
      displayColumn = measured.columnAt(chunk.length)
      measuredEnd = chunkEnd
    }
    return displayColumn
  }

  /**
   * Resolves display-column carry at each segment context start in one forward pass.
   * The source window is already bounded by MAX_LINE_READ_BYTES; each Compose
   * measurement remains capped at MeasuredDisplayColumnResolver.MAX_MEASURE_UTF16_UNITS.
   * Context overlap is intentional: each segment receives the exact display column
   * at its own context start, not the previous segment's core-end column.
   */
  private fun resolveSegmentInitialDisplayColumns(
    sourceText: String,
    sourceWindowStartUtf16: Long,
    segments: List<LongLineLayoutSegment>,
    style: TextStyle,
    tabWidth: Int,
    initialDisplayColumn: Int,
  ): Map<Int, Int> {
    if (segments.isEmpty()) return emptyMap()
    val graphemes = GraphemeLayoutIndex(sourceWindowStartUtf16, sourceText)
    val resolver = MeasuredDisplayColumnResolver(
      tabStopCalculator = TabStopCalculator(tabWidth),
    )
    val result = HashMap<Int, Int>(segments.size)
    var measuredEnd = 0
    var displayColumn = initialDisplayColumn
    for (segment in segments) {
      val target = (segment.contextStartUtf16 - sourceWindowStartUtf16).toInt()
      require(target in measuredEnd..sourceText.length) {
        "Long-line segment context starts must be monotonically ordered"
      }
      while (measuredEnd < target) {
        val desiredEnd = minOf(
          target,
          measuredEnd + MeasuredDisplayColumnResolver.MAX_MEASURE_UTF16_UNITS,
        )
        var chunkEnd = graphemes.floorBoundary(
          Math.addExact(sourceWindowStartUtf16, desiredEnd.toLong()),
        ).minus(sourceWindowStartUtf16).toInt()
        if (chunkEnd <= measuredEnd) {
          chunkEnd = graphemes.nextBoundary(
            Math.addExact(sourceWindowStartUtf16, measuredEnd.toLong()),
          ).minus(sourceWindowStartUtf16).toInt()
        }
        require(chunkEnd > measuredEnd && chunkEnd <= target) {
          "Unable to advance display-column carry at a grapheme boundary"
        }
        val chunk = sourceText.substring(measuredEnd, chunkEnd)
        val measured = resolver.resolve(
          text = chunk,
          textMeasurer = textMeasurer,
          style = style,
          initialDisplayColumn = displayColumn,
        )
        displayColumn = measured.columnAt(chunk.length)
        measuredEnd = chunkEnd
      }
      result[segment.index] = displayColumn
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
    tabExpansionMap: TabExpansionMap? = null,
  ): List<TextCaretStopLayout> {
    require(rangeStartUtf16 <= rangeEndUtf16)
    val graphemes = GraphemeLayoutIndex(0L, text)
    val paragraphDirection = layout.getParagraphDirection(visualLineIndex).toEditorDirection()
    val origin = when (paragraphDirection) {
      BidiRunDirection.LTR -> layout.getLineLeft(visualLineIndex)
      BidiRunDirection.RTL -> layout.getLineRight(visualLineIndex)
    }
    val result = ArrayList<TextCaretStopLayout>()
    for (localOffsetLong in graphemes.boundaryOffsets()) {
      val localOffset = localOffsetLong.toInt()
      val beforeSourceOffset = Math.addExact(
        windowStartUtf16,
        (tabExpansionMap?.toSourceOffset(localOffset, HitTestAffinity.BEFORE)
          ?: localOffset).toLong(),
      )
      val afterSourceOffset = Math.addExact(
        windowStartUtf16,
        (tabExpansionMap?.toSourceOffset(localOffset, HitTestAffinity.AFTER)
          ?: localOffset).toLong(),
      )
      val beforeInRange = beforeSourceOffset in rangeStartUtf16..rangeEndUtf16
      val afterInRange = afterSourceOffset in rangeStartUtf16..rangeEndUtf16
      if (!beforeInRange && !afterInRange) continue

      val beforeDocumentOffset = if (beforeInRange) {
        snapshot.offsetAt(
          TextCoordinate(logicalLine, beforeSourceOffset, TextCoordinateEncoding.UTF16),
        )
      } else {
        null
      }
      val afterDocumentOffset = if (afterInRange) {
        snapshot.offsetAt(
          TextCoordinate(logicalLine, afterSourceOffset, TextCoordinateEncoding.UTF16),
        )
      } else {
        null
      }
      if (text.isEmpty()) {
        val documentOffset = checkNotNull(afterDocumentOffset ?: beforeDocumentOffset)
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
      val beforeX = if (localOffset > 0 && beforeInRange) {
        origin + layout.getHorizontalPosition(
          localOffset,
          beforeDirection == paragraphDirection,
        ) + horizontalOffsetPx - horizontalScrollPx
      } else {
        null
      }
      val afterX = if (localOffset < text.length && afterInRange) {
        origin + layout.getHorizontalPosition(
          localOffset,
          afterDirection == paragraphDirection,
        ) + horizontalOffsetPx - horizontalScrollPx
      } else {
        null
      }

      when {
        beforeX == null && afterX != null -> result += TextCaretStopLayout(
          checkNotNull(afterDocumentOffset), afterX, HitTestAffinity.AFTER,
        )
        afterX == null && beforeX != null -> result += TextCaretStopLayout(
          checkNotNull(beforeDocumentOffset), beforeX, HitTestAffinity.BEFORE,
        )
        beforeX != null && afterX != null &&
          beforeDocumentOffset == afterDocumentOffset &&
          kotlin.math.abs(beforeX - afterX) <= CARET_POSITION_EPSILON_PX ->
          result += TextCaretStopLayout(
            checkNotNull(afterDocumentOffset), afterX, HitTestAffinity.AFTER,
          )
        beforeX != null && afterX != null -> {
          result += TextCaretStopLayout(
            checkNotNull(beforeDocumentOffset), beforeX, HitTestAffinity.BEFORE,
          )
          result += TextCaretStopLayout(
            checkNotNull(afterDocumentOffset), afterX, HitTestAffinity.AFTER,
          )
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
    documentId = snapshot.documentId,
    visualLines = emptyList(),
    contentWidthPx = 0f,
    contentHeightPx = 0f,
    hasMoreAbove = visibleRange.start.byteOffset > 0L,
    hasMoreBelow = visibleRange.end.byteOffset < snapshot.byteLength,
    documentId = snapshot.documentId,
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
