package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingEditRebaserTest {
  private val documentId = DocumentId("fold-rebase")
  private val before = DocumentVersion(10L)
  private val after = DocumentVersion(11L)

  @Test
  fun shiftsOnlyRegionsAfterExactEditsAndRecomputesParents() {
    val source = snapshot(
      region("outer", 100, 500),
      region("inner", 200, 300, parentId = "outer"),
      region("later", 700, 800),
    )
    val batch = batch(
      edit(10, 20, 10, 35),
      edit(50, 60, 65, 70),
    )

    val result = assertNotNullRebase(source, batch)
    assertEquals(listOf("outer", "inner", "later"), result.regions.map { it.id })
    assertEquals(range(120, 520), result.regions[0].range)
    assertEquals(range(220, 320), result.regions[1].range)
    assertEquals("outer", result.regions[1].parentId)
    assertEquals(range(720, 820), result.regions[2].range)
    assertEquals(after, result.documentVersion)
  }

  @Test
  fun editInsideFoldOpensThatFoldButRetainsUnaffectedSiblings() {
    val source = snapshot(
      region("outer", 100, 500),
      region("inner", 200, 300, parentId = "outer"),
      region("sibling", 700, 800),
    )
    val result = assertNotNullRebase(source, batch(edit(250, 260, 250, 270)))

    assertEquals(listOf("sibling"), result.regions.map { it.id })
    assertEquals(range(710, 810), result.regions.single().range)
  }

  @Test
  fun insertionAtStartMovesRegionAndInsertionAtEndDoesNotExpandIt() {
    val source = snapshot(region("fold", 100, 200))
    val atStart = assertNotNullRebase(source, batch(edit(100, 100, 100, 105)))
    assertEquals(range(105, 205), atStart.regions.single().range)

    val atEnd = assertNotNullRebase(source, batch(edit(200, 200, 200, 205)))
    assertEquals(range(100, 200), atEnd.regions.single().range)
  }

  @Test
  fun rangeScopedSnapshotIsRejectedWhenItsComputationScopeIsTouched() {
    val source = FoldingSnapshot(
      documentId,
      before,
      listOf(region("fold", 120, 180)),
      computedRange = range(100, 200),
      isComplete = false,
    )

    assertNull(FoldingEditRebaser().rebase(source, batch(edit(150, 160, 150, 170))))
  }

  @Test
  fun rangeScopedSnapshotAndRegionsShiftTogetherWhenEditIsBeforeScope() {
    val source = FoldingSnapshot(
      documentId,
      before,
      listOf(region("fold", 120, 180)),
      computedRange = range(100, 200),
      isComplete = false,
    )
    val result = assertNotNullRebase(source, batch(edit(0, 10, 0, 30)))

    assertEquals(range(120, 220), result.computedRange)
    assertEquals(range(140, 200), result.regions.single().range)
    assertTrue(!result.isComplete)
  }

  @Test
  fun usesLongByteOffsetsWithoutNarrowing() {
    val start = Int.MAX_VALUE.toLong() + 50_000L
    val source = snapshot(region("large", start, start + 500L))
    val result = assertNotNullRebase(source, batch(edit(0, 0, 0, 9)))

    assertEquals(range(start + 9L, start + 509L), result.regions.single().range)
  }

  @Test
  fun rejectsStaleSnapshotAndAmbiguousOrOverlappingEditMappings() {
    val stale = FoldingSnapshot(documentId, DocumentVersion(9L), listOf(region("fold", 10, 20)))
    assertNull(FoldingEditRebaser().rebase(stale, batch(edit(0, 0, 0, 1))))

    assertTrue(runCatching {
      FoldingEditBatch(
        documentId,
        before,
        after,
        listOf(edit(0, 10, 0, 10), edit(5, 15, 10, 20)),
      )
    }.exceptionOrNull() is IllegalArgumentException)

    assertTrue(runCatching {
      FoldingEditBatch(
        documentId,
        before,
        after,
        listOf(edit(5, 5, 5, 6), edit(5, 5, 6, 7)),
      )
    }.exceptionOrNull() is IllegalArgumentException)

    assertTrue(runCatching {
      FoldingEditBatch(
        documentId,
        before,
        after,
        listOf(edit(10, 20, 11, 21)),
      )
    }.exceptionOrNull() is IllegalArgumentException)
  }

  private fun assertNotNullRebase(
    snapshot: FoldingSnapshot,
    batch: FoldingEditBatch,
  ): FoldingSnapshot = checkNotNull(FoldingEditRebaser().rebase(snapshot, batch))

  private fun snapshot(vararg regions: FoldRegion) =
    FoldingSnapshot(documentId, before, regions.toList())

  private fun region(id: String, start: Long, end: Long, parentId: String? = null) =
    FoldRegion(id = id, range = range(start, end), parentId = parentId)

  private fun edit(oldStart: Long, oldEnd: Long, newStart: Long, newEnd: Long) =
    FoldingEditDelta(range(oldStart, oldEnd), range(newStart, newEnd))

  private fun batch(vararg edits: FoldingEditDelta) =
    FoldingEditBatch(documentId, before, after, edits.toList())

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
