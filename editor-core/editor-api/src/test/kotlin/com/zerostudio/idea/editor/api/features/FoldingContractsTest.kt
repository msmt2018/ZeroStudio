package com.zerostudio.idea.editor.api.features

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingContractsTest {
  private val documentId = DocumentId("document")
  private val version = DocumentVersion(7)

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private fun region(
    id: String,
    start: Long,
    end: Long,
    parentId: String? = null,
    collapsedByDefault: Boolean = false,
    source: FoldRegionSource = FoldRegionSource.SYNTAX_TREE,
  ) = FoldRegion(
    id = id,
    range = range(start, end),
    parentId = parentId,
    collapsedByDefault = collapsedByDefault,
    source = source,
  )

  @Test
  fun snapshotCanonicalizesNestedRegionsAndPreservesFullRanges() {
    val child = region("child", 10, 40, parentId = "root")
    val root = region("root", 0, 100, collapsedByDefault = true)
    val sibling = region("sibling", 50, 90, source = FoldRegionSource.INDENTATION)

    val snapshot = FoldingSnapshot(documentId, version, listOf(sibling, child, root))

    assertEquals(listOf(root, child, sibling), snapshot.regions)
    assertEquals(child, snapshot.region("child"))
    assertEquals(FoldRegionSource.INDENTATION, snapshot.region("sibling")?.source)
  }

  @Test
  fun snapshotRejectsDuplicateIdsAndCrossingRanges() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldingSnapshot(
        documentId,
        version,
        listOf(region("same", 0, 10), region("same", 20, 30)),
      )
    }

    assertThrows(IllegalArgumentException::class.java) {
      FoldingSnapshot(
        documentId,
        version,
        listOf(region("outer", 0, 50), region("crossing", 20, 60)),
      )
    }
  }

  @Test
  fun snapshotRequiresValidParentContainment() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldingSnapshot(
        documentId,
        version,
        listOf(region("child", 10, 20, parentId = "missing")),
      )
    }

    assertThrows(IllegalArgumentException::class.java) {
      FoldingSnapshot(
        documentId,
        version,
        listOf(
          region("parent", 0, 10),
          region("child", 10, 20, parentId = "parent"),
        ),
      )
    }
  }

  @Test
  fun partialSnapshotMustBeRangeScopedAndReturnIntersectingWholeRegions() {
    assertThrows(IllegalArgumentException::class.java) {
      FoldingSnapshot(documentId, version, emptyList(), isComplete = false)
    }

    val snapshot = FoldingSnapshot(
      documentId = documentId,
      documentVersion = version,
      regions = listOf(region("block", 0, 100)),
      computedRange = range(40, 60),
      isComplete = false,
    )

    assertEquals(range(0, 100), snapshot.regions.single().range)
    assertFalse(snapshot.isComplete)
  }

  @Test
  fun snapshotDefensivelyCopiesAndLocksRegionList() {
    val source = mutableListOf(region("block", 0, 100))
    val snapshot = FoldingSnapshot(documentId, version, source)
    source.clear()

    assertEquals(1, snapshot.regions.size)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (snapshot.regions as MutableList<FoldRegion>).clear()
    }
  }

  @Test
  fun foldingStateSeparatesUserChoiceFromProviderCandidates() {
    val snapshot = FoldingSnapshot(
      documentId,
      version,
      listOf(
        region("root", 0, 100, collapsedByDefault = true),
        region("child", 10, 40, parentId = "root"),
      ),
    )
    val initial = FoldingState.initial(snapshot)
    assertTrue(initial.isCollapsed("root"))
    assertFalse(initial.isCollapsed("child"))

    val expanded = initial.setCollapsed(snapshot, "root", collapsed = false)
    val collapsed = expanded.setCollapsed(snapshot, "child", collapsed = true)

    assertTrue(initial.isCollapsed("root"))
    assertFalse(expanded.isCollapsed("root"))
    assertTrue(collapsed.isCollapsed("child"))
    assertFalse(collapsed.isCollapsed("root"))
  }

  @Test
  fun foldStateRejectsStaleSnapshotsAndUnknownRegions() {
    val snapshot = FoldingSnapshot(documentId, version, listOf(region("block", 0, 100)))
    val state = FoldingState.initial(snapshot)

    assertThrows(IllegalArgumentException::class.java) {
      state.setCollapsed(
        FoldingSnapshot(documentId, DocumentVersion(8), listOf(region("block", 0, 100))),
        "block",
        true,
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      state.setCollapsed(snapshot, "unknown", true)
    }
  }

  @Test
  fun partialReconciliationPreservesOffscreenStateWhileCompleteReconciliationPrunesStaleIds() {
    val initial = FoldingState(documentId, version, setOf("visible", "offscreen", "removed"))
    val partial = FoldingSnapshot(
      documentId,
      DocumentVersion(8),
      listOf(region("visible", 0, 20)),
      computedRange = range(0, 20),
      isComplete = false,
    )
    val afterPartial = initial.reconcile(partial)
    assertEquals(setOf("visible", "offscreen", "removed"), afterPartial.collapsedRegionIds)

    val complete = FoldingSnapshot(
      documentId,
      DocumentVersion(9),
      listOf(region("visible", 0, 20), region("offscreen", 30, 50)),
    )
    val afterComplete = afterPartial.reconcile(complete)
    assertEquals(DocumentVersion(9), afterComplete.documentVersion)
    assertEquals(setOf("visible", "offscreen"), afterComplete.collapsedRegionIds)
    assertNull(complete.region("removed"))
  }

  @Test
  fun foldingStateDefensivelyCopiesCollapsedIds() {
    val ids = linkedSetOf("one", "two")
    val state = FoldingState(documentId, version, ids)
    ids.clear()

    assertEquals(setOf("one", "two"), state.collapsedRegionIds)
    assertThrows(UnsupportedOperationException::class.java) {
      @Suppress("UNCHECKED_CAST")
      (state.collapsedRegionIds as MutableSet<String>).clear()
    }
  }
}
