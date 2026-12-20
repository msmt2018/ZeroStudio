package com.zerostudio.idea.editor.language.core

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementCategory
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementKindId
import com.zerostudio.idea.editor.language.api.ElementTraversalRequest
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.TraversalOrder
import com.zerostudio.idea.editor.language.core.api.CancellationProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IndexedLanguageStructureSnapshotTest {
  @Test
  fun pagesDirectChildrenWithoutChangingOrder() {
    val snapshot = snapshot()
    val first = snapshot.children(ElementId("root"), offset = 0, limit = 1)
    val second = snapshot.children(ElementId("root"), offset = first.nextOffset!!, limit = 2)

    assertEquals(listOf("a"), first.elements.map { it.id.value })
    assertEquals(1L, first.nextOffset)
    assertEquals(listOf("b", "c"), second.elements.map { it.id.value })
    assertTrue(second.isComplete)
    snapshot.close()
  }

  @Test
  fun traversesPreOrderAndBreadthFirst() {
    val snapshot = snapshot()
    val preOrder = mutableListOf<String>()
    snapshot.traverse(
      ElementTraversalRequest(ElementId("root"), TraversalOrder.PRE_ORDER),
    ) { element, _ ->
      preOrder += element.id.value
      true
    }

    val breadthFirst = mutableListOf<String>()
    snapshot.traverse(
      ElementTraversalRequest(ElementId("root"), TraversalOrder.BREADTH_FIRST),
    ) { element, _ ->
      breadthFirst += element.id.value
      true
    }

    assertEquals(listOf("root", "a", "b", "c"), preOrder)
    assertEquals(listOf("root", "a", "b", "c"), breadthFirst)
    snapshot.close()
  }

  @Test
  fun traversesPostOrderChildrenBeforeTheirParent() {
    val snapshot = nestedSnapshot()
    val visited = mutableListOf<Pair<String, Int>>()

    val summary = snapshot.traverse(
      ElementTraversalRequest(
        startId = ElementId("root"),
        order = TraversalOrder.POST_ORDER,
      ),
    ) { element, depth ->
      visited += element.id.value to depth
      true
    }

    assertEquals(
      listOf("a1" to 2, "a2" to 2, "a" to 1, "b" to 1, "root" to 0),
      visited,
    )
    assertEquals(5, summary.visitedElements)
    assertFalse(summary.isTruncated)
    snapshot.close()
  }

  @Test
  fun postOrderTraversalHonorsDepthAndElementBudgets() {
    val snapshot = nestedSnapshot()
    val depthVisited = mutableListOf<String>()
    val depthSummary = snapshot.traverse(
      ElementTraversalRequest(
        startId = ElementId("root"),
        order = TraversalOrder.POST_ORDER,
        maxDepth = 1,
      ),
    ) { element, _ ->
      depthVisited += element.id.value
      true
    }

    assertEquals(listOf("a", "b", "root"), depthVisited)
    assertEquals(3, depthSummary.visitedElements)
    assertTrue(depthSummary.isTruncated)

    val budgetVisited = mutableListOf<String>()
    val budgetSummary = snapshot.traverse(
      ElementTraversalRequest(
        startId = ElementId("root"),
        order = TraversalOrder.POST_ORDER,
        maxElements = 3,
      ),
    ) { element, _ ->
      budgetVisited += element.id.value
      true
    }

    assertEquals(3, budgetSummary.visitedElements)
    assertTrue(budgetSummary.isTruncated)
    assertEquals(3, budgetVisited.size)
    snapshot.close()
  }

  @Test
  fun traversalHonorsElementBudgetAndCancellation() {
    val snapshot = snapshot()
    val summary = snapshot.traverse(
      ElementTraversalRequest(
        startId = ElementId("root"),
        maxElements = 2,
      ),
    ) { _, _ -> true }

    assertEquals(2, summary.visitedElements)
    assertTrue(summary.isTruncated)

    val cancelled = object : CancellationProbe {
      override fun ensureActive() {
        throw IllegalStateException("cancelled")
      }
    }
    org.junit.Assert.assertThrows(IllegalStateException::class.java) {
      snapshot.traverse(
        ElementTraversalRequest(
          startId = ElementId("root"),
          cancellation = cancelled,
        ),
      ) { _, _ -> true }
    }
    snapshot.close()
  }

  @Test
  fun rejectsDuplicateAndInconsistentTreeNodes() {
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      IndexedLanguageStructureSnapshot(
        identity(),
        ElementId("root"),
        listOf(element("root", children = listOf("a")), element("a"), element("a")),
        true,
      )
    }

    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      IndexedLanguageStructureSnapshot(
        identity(),
        ElementId("root"),
        listOf(element("root", children = listOf("missing"))),
        true,
      )
    }
  }

  @Test
  fun rejectsUseAfterClose() {
    val snapshot = snapshot()
    snapshot.close()
    assertTrue(snapshot.isComplete)
    org.junit.Assert.assertThrows(IllegalStateException::class.java) {
      snapshot.find(ElementId("root"))
    }
  }

  private fun nestedSnapshot() = IndexedLanguageStructureSnapshot(
    identity(),
    ElementId("root"),
    listOf(
      element("root", children = listOf("a", "b"), end = 10),
      element("a", parent = "root", children = listOf("a1", "a2"), start = 1, end = 6),
      element("a1", parent = "a", start = 2, end = 3),
      element("a2", parent = "a", start = 4, end = 5),
      element("b", parent = "root", start = 7, end = 8),
    ),
    true,
  )

  private fun snapshot() = IndexedLanguageStructureSnapshot(
    identity(),
    ElementId("root"),
    listOf(
      element("root", children = listOf("a", "b", "c"), end = 10),
      element("a", parent = "root", start = 1, end = 2),
      element("b", parent = "root", start = 3, end = 4),
      element("c", parent = "root", start = 5, end = 6),
    ),
    true,
  )

  private fun identity() = LanguageFileIdentity(
    documentId = DocumentId("document.test"),
    documentVersion = DocumentVersion(1),
    languageId = "test",
    frontendId = com.zerostudio.idea.editor.language.api.FrontendId("frontend.test"),
    frontendRevision = "1",
  )

  private fun element(
    id: String,
    parent: String? = null,
    children: List<String> = emptyList(),
    start: Long = 0,
    end: Long = 10,
  ) = LanguageElement(
    id = ElementId(id),
    kind = ElementKindId("test.node"),
    category = ElementCategory.OTHER,
    range = TextRange(TextOffset(start), TextOffset(end)),
    parentId = parent?.let(::ElementId),
    childIds = children.map(::ElementId),
  )
}
