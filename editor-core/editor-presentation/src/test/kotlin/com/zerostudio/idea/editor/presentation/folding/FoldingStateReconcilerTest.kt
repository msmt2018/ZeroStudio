package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingStateReconcilerTest {
  private val documentId = DocumentId("fold-state")
  private val version = DocumentVersion(20L)

  @Test
  fun fullSnapshotDropsRemovedIdsAndPreservesExplicitExpansion() {
    val previous = snapshot(
      region("kept", 10, 50),
      region("removed", 60, 90),
      region("expanded", 100, 150),
    )
    val state = FoldingState(documentId, version, setOf("kept", "removed"))
    val next = snapshot(region("kept", 10, 50), region("expanded", 100, 150))

    val result = FoldingStateReconciler().reconcile(previous, state, next)

    assertEquals(setOf("kept"), result.collapsedRegionIds)
  }

  @Test
  fun sameVersionRangeRefreshPrunesOnlyIdsInItsScope() {
    val previous = snapshot(
      region("inside", 20, 40),
      region("outside", 200, 240),
    )
    val state = FoldingState(documentId, version, setOf("inside", "outside"))
    val next = FoldingSnapshot(
      documentId,
      version,
      emptyList(),
      computedRange = range(0, 100),
      isComplete = false,
    )

    val result = FoldingStateReconciler().reconcile(previous, state, next)

    assertEquals(setOf("outside"), result.collapsedRegionIds)
  }

  @Test
  fun sameVersionRangeRefreshRetainsIdsReturnedAgain() {
    val previous = snapshot(region("inside", 20, 40), region("outside", 200, 240))
    val state = FoldingState(documentId, version, setOf("inside", "outside"))
    val next = FoldingSnapshot(
      documentId,
      version,
      listOf(region("inside", 20, 40)),
      computedRange = range(0, 100),
      isComplete = false,
    )

    assertEquals(
      setOf("inside", "outside"),
      FoldingStateReconciler().reconcile(previous, state, next).collapsedRegionIds,
    )
  }

  @Test
  fun newerPartialSnapshotDoesNotPruneWithoutExactEditMapping() {
    val previous = snapshot(region("old", 20, 40), region("far", 500, 600))
    val state = FoldingState(documentId, version, setOf("old", "far"))
    val next = FoldingSnapshot(
      documentId,
      DocumentVersion(21L),
      listOf(region("new", 25, 45, collapsedByDefault = true)),
      computedRange = range(0, 100),
      isComplete = false,
    )

    val result = FoldingStateReconciler().reconcile(previous, state, next)

    assertEquals(setOf("old", "far", "new"), result.collapsedRegionIds)
    assertEquals(DocumentVersion(21L), result.documentVersion)
  }

  @Test
  fun newlyDiscoveredDefaultCollapsedRegionIsAppliedOnce() {
    val previous = snapshot(region("known", 10, 50))
    val expanded = FoldingState(documentId, version, emptySet())
    val next = snapshot(
      region("known", 10, 50, collapsedByDefault = true),
      region("new", 60, 90, collapsedByDefault = true),
    )

    val result = FoldingStateReconciler().reconcile(previous, expanded, next)

    assertEquals(setOf("new"), result.collapsedRegionIds)
  }

  @Test
  fun rejectsForeignDocumentAndVersionRegression() {
    val previous = snapshot(region("fold", 10, 50))
    val state = FoldingState(documentId, version, setOf("fold"))
    val foreign = FoldingSnapshot(
      DocumentId("other"),
      version,
      listOf(region("fold", 10, 50)),
    )
    assertTrue(runCatching {
      FoldingStateReconciler().reconcile(previous, state, foreign)
    }.exceptionOrNull() is IllegalArgumentException)

    val stale = FoldingSnapshot(documentId, DocumentVersion(19L), listOf(region("fold", 10, 50)))
    assertTrue(runCatching {
      FoldingStateReconciler().reconcile(previous, state, stale)
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun retainedOutOfScopeIdsSurviveSubsequentPartialRefreshes() {
    val previous = FoldingSnapshot(
      documentId,
      version,
      listOf(region("inside", 20, 40)),
      computedRange = range(0, 100),
      isComplete = false,
    )
    val retainedState = FoldingState(documentId, version, setOf("inside", "outside"))
    val next = FoldingSnapshot(
      documentId,
      DocumentVersion(21L),
      listOf(region("new-inside", 25, 45)),
      computedRange = range(0, 100),
      isComplete = false,
    )
    val nextState = FoldingStateReconciler().reconcile(previous, retainedState, next)
    assertEquals(setOf("inside", "outside"), nextState.collapsedRegionIds)

    val following = FoldingSnapshot(
      documentId,
      DocumentVersion(22L),
      listOf(region("newer-inside", 30, 50)),
      computedRange = range(0, 100),
      isComplete = false,
    )
    val followingState = FoldingStateReconciler().reconcile(next, nextState, following)
    assertEquals(setOf("inside", "outside"), followingState.collapsedRegionIds)
  }

  private fun snapshot(vararg regions: FoldRegion) =
    FoldingSnapshot(documentId, version, regions.toList())

  private fun region(
    id: String,
    start: Long,
    end: Long,
    collapsedByDefault: Boolean = false,
  ) = FoldRegion(
    id = id,
    range = range(start, end),
    collapsedByDefault = collapsedByDefault,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
