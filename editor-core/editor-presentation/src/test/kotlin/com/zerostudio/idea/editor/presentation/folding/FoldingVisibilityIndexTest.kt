package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.layout.VisualLineLayout
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.presentation.layout.VisualLineIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingVisibilityIndexTest {
  private val documentId = DocumentId("visibility")
  private val version = DocumentVersion(7L)

  @Test
  fun hidesWrappedFragmentsAndMapsRowsBothWays() {
    val snapshot = snapshot(region("block", 0, 30))
    val state = FoldingState(documentId, version, setOf("block"))
    val layout = visualIndex(
      line(0, 0, 0, 5), line(0, 1, 5, 10),
      line(1, 0, 10, 20), line(2, 0, 20, 30), line(3, 0, 30, 40),
    )
    val index = FoldingVisibilityIndex.build(snapshot, state, layout, resolver(
      0L to TextPosition(0, 0), 30L to TextPosition(3, 0),
    ))

    assertEquals(5, index.innerVisualLineCount)
    assertEquals(2, index.hiddenVisualLineCount)
    assertEquals(3, index.visibleVisualLineCount)
    assertTrue(index.isHidden(2))
    assertTrue(index.isHidden(3))
    assertFalse(index.isHidden(4))
    assertEquals(1, index.toVisibleIndex(2))
    assertEquals(1, index.toVisibleIndex(3))
    assertEquals(4, index.toInnerIndex(2))
    assertEquals(listOf(2, 4), index.hiddenVisualLineRanges().toList())
    assertEquals(1, index.placeholders.single().visualLineIndex)
  }

  @Test
  fun nestedAndAdjacentFoldsMergeAndHiddenChildPlaceholderIsSuppressed() {
    val snapshot = snapshot(
      region("outer", 0, 50), region("inner", 10, 30), region("next", 50, 70),
    )
    val state = FoldingState(documentId, version, setOf("outer", "inner", "next"))
    val layout = visualIndex(
      line(0, 0, 0, 10), line(1, 0, 10, 20), line(2, 0, 20, 30),
      line(3, 0, 30, 40), line(4, 0, 40, 50), line(5, 0, 50, 60),
      line(6, 0, 60, 70), line(7, 0, 70, 80),
    )
    val index = FoldingVisibilityIndex.build(snapshot, state, layout, resolver(
      0L to TextPosition(0, 0), 10L to TextPosition(1, 0),
      30L to TextPosition(3, 0), 50L to TextPosition(5, 0),
      70L to TextPosition(7, 0),
    ))

    assertEquals(setOf("outer", "next"), index.placeholders.map { it.regionId }.toSet())
    assertEquals(listOf(1, 5, 6, 7), index.hiddenVisualLineRanges().toList())
  }

  @Test
  fun halfOpenFoldEndAtNextLineStartDoesNotHideThatLine() {
    val index = FoldingVisibilityIndex.build(
      snapshot(region("block", 0, 20)),
      FoldingState(documentId, version, setOf("block")),
      visualIndex(line(0, 0, 0, 10), line(1, 0, 10, 20), line(2, 0, 20, 30)),
      resolver(0L to TextPosition(0, 0), 20L to TextPosition(2, 0)),
    )
    assertEquals(listOf(1, 2), index.hiddenVisualLineRanges().toList())
    assertEquals(2, index.visibleVisualLineCount)
  }

  @Test
  fun rejectsStaleLayoutAndForeignState() {
    val snapshot = snapshot(region("block", 0, 20))
    val state = FoldingState(documentId, version, setOf("block"))
    val stale = VisualLineIndex(EditorLayoutSnapshot(
      DocumentVersion(6L), range(0, 20), listOf(line(0, 0, 0, 20)),
      10f, 20f, false, false,
    ))
    assertTrue(runCatching {
      FoldingVisibilityIndex.build(snapshot, state, stale, resolver(0L to TextPosition(0, 0)))
    }.exceptionOrNull() is IllegalArgumentException)

    assertTrue(runCatching {
      FoldingVisibilityIndex.build(
        snapshot, FoldingState(DocumentId("other"), version, setOf("block")),
        visualIndex(line(0, 0, 0, 20)), resolver(0L to TextPosition(0, 0)),
      )
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun rejectsLineResolverFromAnotherDocumentVersion() {
    val snapshot = snapshot(region("block", 0, 20))
    val state = FoldingState(documentId, version, setOf("block"))
    val staleResolver = FoldingLineResolver(DocumentId("other"), version) {
      TextPosition(0, 0)
    }
    assertTrue(runCatching {
      FoldingVisibilityIndex.build(
        snapshot, state, visualIndex(line(0, 0, 0, 20)), staleResolver,
      )
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun uncollapsedStateLeavesAllRowsVisible() {
    val index = FoldingVisibilityIndex.build(
      snapshot(region("block", 0, 20)),
      FoldingState(documentId, version),
      visualIndex(line(0, 0, 0, 20), line(1, 0, 20, 30)),
      resolver(0L to TextPosition(0, 0), 20L to TextPosition(1, 0)),
    )
    assertEquals(0, index.hiddenVisualLineCount)
    assertEquals(2, index.visibleVisualLineCount)
    assertTrue(index.placeholders.isEmpty())
    assertTrue(index.hiddenVisualLineRanges().isEmpty())
  }

  @Test
  fun partialSnapshotIgnoresOutOfScopeCollapsedIdsForViewportMapping() {
    val snapshot = FoldingSnapshot(
      documentId, version, listOf(region("block", 0, 30)),
      computedRange = range(0, 40), isComplete = false,
    )
    val state = FoldingState(documentId, version, setOf("block", "outside-viewport"))
    val index = FoldingVisibilityIndex.build(
      snapshot,
      state,
      visualIndex(line(0, 0, 0, 10), line(1, 0, 10, 20), line(2, 0, 20, 30)),
      resolver(0L to TextPosition(0, 0), 30L to TextPosition(3, 0)),
    )
    assertEquals(1, index.visibleVisualLineCount)
    assertEquals(2, index.hiddenVisualLineCount)
  }

  @Test
  fun viewportEntirelyInsideCollapsedBodyHasNoInventedVisibleRow() {
    val snapshot = snapshot(region("block", 0, 100))
    val state = FoldingState(documentId, version, setOf("block"))
    val index = FoldingVisibilityIndex.build(
      snapshot,
      state,
      visualIndex(line(5, 0, 50, 60), line(6, 0, 60, 70), line(7, 0, 70, 80)),
      resolver(0L to TextPosition(0, 0), 100L to TextPosition(10, 0)),
    )
    assertEquals(0, index.visibleVisualLineCount)
    assertNull(index.toVisibleIndex(0))
    assertTrue(index.placeholders.isEmpty())
  }

  private fun snapshot(vararg regions: FoldRegion) =
    FoldingSnapshot(documentId, version, regions.toList())
  private fun region(id: String, start: Long, end: Long) = FoldRegion(id, range(start, end))
  private fun line(logical: Long, fragment: Int, start: Long, end: Long) =
    VisualLineLayout(logical, fragment, range(start, end), 0f, 10f, 8f)
  private fun visualIndex(vararg lines: VisualLineLayout) = VisualLineIndex(
    EditorLayoutSnapshot(version, range(0, 100), lines.toList(), 100f, 10f, false, false),
  )
  private fun resolver(vararg positions: Pair<Long, TextPosition>) =
    FoldingLineResolver(documentId, version) { offset ->
      positions.firstOrNull { it.first == offset.byteOffset }?.second
        ?: error("No test coordinate for byte offset " + offset.byteOffset)
    }
  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))
}
