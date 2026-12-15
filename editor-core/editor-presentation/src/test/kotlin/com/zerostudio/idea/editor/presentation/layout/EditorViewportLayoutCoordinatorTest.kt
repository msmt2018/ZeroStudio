package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorViewportLayoutCoordinatorTest {
  private val documentId = DocumentId("viewport-layout-document")

  @Test
  fun changeStrictlyAfterVisibleRangeRebindsGeometryToNewVersion() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(1L),
    )
    val initialLayout = layout(version = 1L)
    assertTrue(coordinator.installLayout(initialLayout))

    val decision = requireNotNull(
      coordinator.onDocumentChanged(
        change(
          previous = 1L,
          next = 2L,
          ranges = listOf(range(20L, 24L)),
        ),
      ),
    )

    assertFalse(decision.plan.requiresLayout)
    assertTrue(decision.plan.canReuseGeometry)
    assertEquals(LayoutInvalidationReason.CHANGES_AFTER_VIEWPORT, decision.plan.reason)
    assertNotNull(decision.reusableLayout)
    assertEquals(DocumentVersion(2L), decision.reusableLayout!!.documentVersion)
    assertEquals(initialLayout.visualLines, decision.reusableLayout.visualLines)
    assertEquals(DocumentVersion(2L), coordinator.snapshot().documentVersion)
  }

  @Test
  fun visibleChangeInvalidatesRetainedGeometry() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(1L),
    )
    coordinator.installLayout(layout(version = 1L))

    val decision = requireNotNull(
      coordinator.onDocumentChanged(
        change(previous = 1L, next = 2L, ranges = listOf(range(4L, 5L))),
      ),
    )

    assertTrue(decision.plan.requiresLayout)
    assertFalse(decision.plan.canReuseGeometry)
    assertNull(decision.reusableLayout)
    assertNull(coordinator.snapshot().layout)
  }

  @Test
  fun missedCommitVersionForcesFullLayoutInsteadOfUnsafeIncrementalReuse() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(1L),
    )
    coordinator.installLayout(layout(version = 1L))

    val decision = requireNotNull(
      coordinator.onDocumentChanged(
        change(previous = 2L, next = 3L, ranges = listOf(range(30L, 32L))),
      ),
    )

    assertTrue(decision.plan.requiresLayout)
    assertEquals(LayoutInvalidationReason.UNKNOWN_CHANGE_RANGE, decision.plan.reason)
    assertNull(decision.reusableLayout)
  }

  @Test
  fun duplicateAndRegressingCommitReceiptsAreIgnored() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(2L),
    )

    assertNull(coordinator.onDocumentChanged(change(previous = 2L, next = 3L)))
    assertNull(coordinator.onDocumentChanged(change(previous = 1L, next = 2L)))
    assertEquals(DocumentVersion(2L), coordinator.snapshot().documentVersion)
  }

  @Test
  fun constraintChangeDropsLayoutAndRequiresFreshMeasurement() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(1L),
    )
    coordinator.installLayout(layout(version = 1L))

    val decision = coordinator.onConstraintsChanged(DocumentVersion(1L))

    assertTrue(decision.plan.requiresLayout)
    assertEquals(LayoutInvalidationReason.CONSTRAINTS_CHANGED, decision.plan.reason)
    assertNull(decision.reusableLayout)
    assertNull(coordinator.snapshot().layout)
  }

  @Test
  fun olderAsyncLayoutCannotReplaceNewerInstalledLayout() {
    val coordinator = EditorViewportLayoutCoordinator(
      documentId = documentId,
      initialDocumentVersion = DocumentVersion(3L),
    )

    assertFalse(coordinator.installLayout(layout(version = 2L)))
    assertTrue(coordinator.installLayout(layout(version = 3L)))
    assertFalse(coordinator.installLayout(layout(version = 2L)))
    assertEquals(DocumentVersion(3L), coordinator.snapshot().layout?.documentVersion)
  }

  private fun change(
    previous: Long,
    next: Long,
    ranges: List<TextRange> = emptyList(),
  ) = EditResult(
    documentId = documentId,
    previousVersion = DocumentVersion(previous),
    newVersion = DocumentVersion(next),
    changedRanges = ranges,
  )

  private fun layout(version: Long) = EditorLayoutSnapshot(
    documentVersion = DocumentVersion(version),
    visibleRange = range(0L, 10L),
    visualLines = emptyList(),
    contentWidthPx = 320f,
    contentHeightPx = 640f,
    hasMoreAbove = false,
    hasMoreBelow = false,
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
