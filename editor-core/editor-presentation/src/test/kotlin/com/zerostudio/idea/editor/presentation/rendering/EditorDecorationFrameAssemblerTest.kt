package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.HitTestAffinity
import com.zerostudio.idea.editor.api.layout.TextCaretStopLayout
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorDecorationFrameAssemblerTest {
  private val documentId = DocumentId("decoration-frame-test")
  private val version = DocumentVersion(7L)

  @Test
  fun mapsOneProviderDecorationIntoEveryVisibleWrappedFragment() {
    val store = store(
      listOf(decoration("diagnostic", 1, 5)),
    )
    val layout = layout(
      visibleRange = range(0, 6),
      lines = listOf(
        visualLine(0, 3, top = 0f, bottom = 20f, startX = 50f, endX = 80f, intermediateOffsets = listOf(1L)),
        visualLine(3, 6, top = 20f, bottom = 40f, startX = 50f, endX = 80f, intermediateOffsets = listOf(5L)),
      ),
    )
    val assembler = assembler()

    val result = assembler.assemble(
      documentId = documentId,
      documentVersion = version,
      layout = layout,
      viewport = viewport(),
      decorations = store.snapshot(),
    )

    assertEquals(1, result.size)
    assertEquals("diagnostic", result.single().decoration.id)
    assertEquals(listOf(
      EditorDrawRect(60f, 0f, 80f, 20f, 0),
      EditorDrawRect(50f, 20f, 70f, 40f, 0),
    ), result.single().fragments)
    assertEquals(EditorDecorationStyle.WAVY_UNDERLINE, result.single().style)
  }

  @Test
  fun clipsProviderGeometryToTextViewportAndSkipsUnresolvableGraphemeEndpoints() {
    val store = store(listOf(decoration("clipped", 0, 3)))
    val layout = layout(
      visibleRange = range(0, 3),
      lines = listOf(
        VisualLineLayout(
          logicalLine = 0,
          fragmentIndex = 0,
          documentRange = range(0, 3),
          topPx = -4f,
          bottomPx = 24f,
          baselinePx = 18f,
          caretStops = listOf(
            TextCaretStopLayout(TextOffset(0), 12f, HitTestAffinity.AFTER),
            TextCaretStopLayout(TextOffset(3), 80f, HitTestAffinity.BEFORE),
          ),
        ),
      ),
    )

    val result = assembler().assemble(
      documentId,
      version,
      layout,
      viewport(),
      store.snapshot(),
    )

    assertEquals(EditorDrawRect(48f, 0f, 80f, 24f, 0), result.single().fragments.single())
  }

  @Test
  fun doesNotApproximateDecorationEndpointsMissingFromMeasuredCaretStops() {
    val store = store(listOf(decoration("unresolvable", 1, 5)))
    val layout = layout(
      visibleRange = range(0, 6),
      lines = listOf(
        VisualLineLayout(
          logicalLine = 0L,
          fragmentIndex = 0,
          documentRange = range(0, 6),
          topPx = 0f,
          bottomPx = 24f,
          baselinePx = 18f,
          caretStops = listOf(
            TextCaretStopLayout(TextOffset(0), 48f, HitTestAffinity.AFTER),
            TextCaretStopLayout(TextOffset(6), 108f, HitTestAffinity.BEFORE),
          ),
        ),
      ),
    )

    val result = assembler().assemble(
      documentId,
      version,
      layout,
      viewport(),
      store.snapshot(),
    )

    assertTrue(result.isEmpty())
  }

  @Test
  fun rejectsDecorationSnapshotFromAnotherDocumentOrVersion() {
    val layout = layout(range(0, 6), listOf(visualLine(0, 6, 0f, 24f, 48f, 108f)))
    val wrongDocument = DecorationStore(
      DocumentId("other-document"),
      version,
    ).apply {
      replace(source(listOf(decoration("foreign", 1, 2))))
    }.snapshot()
    val wrongVersionStore = DecorationStore(documentId, DocumentVersion(6L)).apply {
      replace(
        DecorationSourceSnapshot(
          sourceId = "provider",
          documentId = documentId,
          documentVersion = DocumentVersion(6L),
          generation = 1L,
          decorations = listOf(decoration("old-version", 1, 2, DocumentVersion(6L))),
        ),
      )
    }.snapshot()

    assertTrue(runCatching {
      assembler().assemble(documentId, version, layout, viewport(), wrongDocument)
    }.exceptionOrNull() is IllegalArgumentException)
    assertTrue(runCatching {
      assembler().assemble(documentId, version, layout, viewport(), wrongVersionStore)
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun unsupportedProviderDecorationStyleDoesNotCreatePaintGeometry() {
    val store = store(listOf(decoration("unmapped", 1, 4)))
    val result = EditorDecorationFrameAssembler(
      styleResolver = { null },
    ).assemble(
      documentId,
      version,
      layout(range(0, 6), listOf(visualLine(0, 6, 0f, 24f, 48f, 108f))),
      viewport(),
      store.snapshot(),
    )

    assertTrue(result.isEmpty())
  }

  private fun assembler() = EditorDecorationFrameAssembler(
    styleResolver = { entry ->
      assertEquals("provider", entry.sourceId)
      EditorDecorationPaintStyle(
        style = EditorDecorationStyle.WAVY_UNDERLINE,
        colorArgb = 0xffff5555.toInt(),
        thicknessPx = 1.5f,
      )
    },
  )

  private fun store(decorations: List<EditorDecoration>) =
    DecorationStore(documentId, version).apply {
      replace(source(decorations))
    }

  private fun source(decorations: List<EditorDecoration>) = DecorationSourceSnapshot(
    sourceId = "provider",
    documentId = documentId,
    documentVersion = version,
    generation = 1L,
    decorations = decorations,
  )

  private fun decoration(
    id: String,
    start: Long,
    end: Long,
    decorationVersion: DocumentVersion = version,
  ) = EditorDecoration(
    id = id,
    kind = DecorationKind.DIAGNOSTIC,
    range = range(start, end),
    documentVersion = decorationVersion,
    priority = 100,
  )

  private fun layout(
    visibleRange: TextRange,
    lines: List<VisualLineLayout>,
  ) = EditorLayoutSnapshot(
    documentVersion = version,
    visibleRange = visibleRange,
    visualLines = lines,
    contentWidthPx = 108f,
    contentHeightPx = 48f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun visualLine(
    start: Long,
    end: Long,
    top: Float,
    bottom: Float,
    startX: Float,
    endX: Float,
    intermediateOffsets: List<Long> = emptyList(),
  ) = VisualLineLayout(
    logicalLine = 0L,
    fragmentIndex = if (start == 0L) 0 else 1,
    documentRange = range(start, end),
    topPx = top,
    bottomPx = bottom,
    baselinePx = top + 18f,
    caretStops = buildList {
      add(TextCaretStopLayout(TextOffset(start), startX, HitTestAffinity.AFTER))
      intermediateOffsets.forEach { offset ->
        require(offset > start && offset < end)
        val fraction = (offset - start).toFloat() / (end - start).toFloat()
        add(
          TextCaretStopLayout(
            TextOffset(offset),
            startX + (endX - startX) * fraction,
            HitTestAffinity.BEFORE,
          ),
        )
      }
      add(TextCaretStopLayout(TextOffset(end), endX, HitTestAffinity.BEFORE))
    },
  )

  private fun viewport() = EditorRenderViewport(
    widthPx = 120f,
    heightPx = 48f,
    gutterWidthPx = 48f,
    backgroundArgb = 0xff101010.toInt(),
    gutterBackgroundArgb = 0xff181818.toInt(),
    lineNumberArgb = 0xff888888.toInt(),
    gutterFontSizePx = 12f,
    gutterHorizontalPaddingPx = 6f,
    gutterMarkerRadiusPx = 4f,
    gutterMarkerGapPx = 3f,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
