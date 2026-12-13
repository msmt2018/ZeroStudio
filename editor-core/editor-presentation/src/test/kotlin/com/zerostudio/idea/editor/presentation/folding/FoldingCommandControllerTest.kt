package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingCommandControllerTest {
  private val documentId = DocumentId("commands")
  private val version = DocumentVersion(1L)

  @Test
  fun foldToggleAndUnfoldAdvanceGenerationOnlyForChanges() {
    val controller = FoldingCommandController()
    val installed = controller.install(snapshot())
    val folded = controller.fold("outer")
    assertTrue(folded.state.isCollapsed("outer"))
    assertEquals(installed.generation + 1L, folded.generation)
    assertEquals(folded.generation, controller.fold("outer").generation)
    val toggled = controller.toggle("outer")
    assertFalse(toggled.state.isCollapsed("outer"))
    assertEquals(folded.generation + 1L, toggled.generation)
  }

  @Test
  fun recursiveCommandsIncludeTheRequestedRegionAndDescendants() {
    val controller = FoldingCommandController()
    controller.install(snapshot())
    assertEquals(
      setOf("outer", "middle", "inner"),
      controller.foldRecursively("outer").state.collapsedRegionIds,
    )
    assertEquals(setOf("outer"), controller.unfoldRecursively("middle").state.collapsedRegionIds)
  }

  @Test
  fun foldAllAndUnfoldAllOperateOnCurrentSnapshot() {
    val controller = FoldingCommandController()
    controller.install(snapshot())
    assertEquals(3, controller.foldAll().state.collapsedRegionIds.size)
    assertTrue(controller.unfoldAll().state.collapsedRegionIds.isEmpty())
  }

  @Test
  fun revealExpandsOnlyContainingCollapsedAncestors() {
    val controller = FoldingCommandController()
    controller.install(snapshot())
    controller.foldAll()
    assertEquals(setOf("outer", "middle", "inner"), controller.reveal(0L).state.collapsedRegionIds)
    assertTrue(controller.reveal(25L).state.collapsedRegionIds.isEmpty())
  }

  @Test
  fun providerRefreshPreservesUserStateAndRejectsVersionRegression() {
    val controller = FoldingCommandController()
    controller.install(snapshot())
    controller.fold("outer")
    val next = FoldingSnapshot(
      documentId, DocumentVersion(2L),
      listOf(region("outer", 0, 100), region("new", 110, 150, collapsed = true)),
    )
    val installed = controller.install(next)
    assertTrue(installed.state.isCollapsed("outer"))
    assertTrue(installed.state.isCollapsed("new"))
    assertTrue(runCatching {
      controller.install(FoldingSnapshot(documentId, version, listOf(region("outer", 0, 100))))
    }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun foldAllKeepsCollapsedIdsOutsidePartialProviderSnapshot() {
    val controller = FoldingCommandController()
    controller.install(snapshot())
    controller.fold("outer")
    val partial = FoldingSnapshot(
      documentId,
      DocumentVersion(2L),
      listOf(region("visible", 110, 150)),
      computedRange = range(100, 200),
      isComplete = false,
    )
    controller.install(partial)
    assertEquals(
      setOf("outer", "visible"),
      controller.foldAll().state.collapsedRegionIds,
    )
  }

  private fun snapshot() = FoldingSnapshot(documentId, version, listOf(
    region("outer", 0, 100), region("middle", 10, 80), region("inner", 20, 40),
  ))
  private fun region(id: String, start: Long, end: Long, collapsed: Boolean = false) =
    FoldRegion(id, range(start, end), collapsedByDefault = collapsed)
  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))
}
