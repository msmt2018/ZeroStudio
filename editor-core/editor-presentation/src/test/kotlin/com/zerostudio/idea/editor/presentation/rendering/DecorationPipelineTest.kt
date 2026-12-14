package com.zerostudio.idea.editor.presentation.rendering

import com.zerostudio.idea.editor.api.features.DecorationKind
import com.zerostudio.idea.editor.api.features.EditorDecoration
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DecorationPipelineTest {
  private val documentId = DocumentId("decoration-document")

  @Test
  fun partialSourcePublicationReplacesOnlyItsRangeAndPreservesOtherSources() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    assertEquals(
      DecorationStoreUpdate.APPLIED,
      store.replace(source("syntax", 1, listOf(decoration("syntax-a", 0, 5), decoration("syntax-b", 20, 25)))),
    )
    assertEquals(
      DecorationStoreUpdate.APPLIED,
      store.replace(source("search", 1, listOf(decoration("search-a", 2, 4)))),
    )

    val update = DecorationSourceSnapshot(
      sourceId = "syntax",
      documentId = documentId,
      documentVersion = DocumentVersion(1),
      generation = 2,
      decorations = listOf(decoration("syntax-c", 22, 24)),
      computedRange = range(20, 30),
    )
    assertEquals(DecorationStoreUpdate.APPLIED, store.replace(update))

    val entries = DecorationMerger().merge(store.snapshot())
    assertEquals(
      setOf("syntax-a", "syntax-c", "search-a"),
      entries.map { it.decoration.id }.toSet(),
    )
    val syntaxState = store.snapshot().sources.single { it.sourceId == "syntax" }
    assertTrue(syntaxState.isWholeDocumentComplete)
    assertTrue(syntaxState.coveredRanges.isEmpty())
  }

  @Test
  fun staleVersionGenerationAndIncompletePublicationCannotReplaceCurrentData() {
    val store = DecorationStore(documentId, DocumentVersion(3))
    assertEquals(
      DecorationStoreUpdate.APPLIED,
      store.replace(source("diagnostics", 1, listOf(decoration("d1", 1, 4, 3)), version = 3)),
    )
    assertEquals(
      DecorationStoreUpdate.STALE_SOURCE_GENERATION,
      store.replace(source("diagnostics", 1, listOf(decoration("stale", 5, 7, 3)), version = 3)),
    )
    assertEquals(
      DecorationStoreUpdate.STALE_DOCUMENT_VERSION,
      store.replace(source("diagnostics", 2, emptyList(), version = 2)),
    )
    assertEquals(
      DecorationStoreUpdate.INCOMPLETE_RESULT_IGNORED,
      store.replace(
        DecorationSourceSnapshot(
          sourceId = "diagnostics",
          documentId = documentId,
          documentVersion = DocumentVersion(3),
          generation = 2,
          decorations = listOf(decoration("partial", 1, 2, 3)),
          computedRange = range(0, 10),
          isComplete = false,
        ),
      ),
    )
    assertEquals(listOf("d1"), store.snapshot().entries.map { it.decoration.id })
  }

  @Test
  fun concurrentProviderPublicationsKeepTheHighestAcceptedGeneration() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    val workers = 12
    val ready = java.util.concurrent.CountDownLatch(workers)
    val start = java.util.concurrent.CountDownLatch(1)
    val finished = java.util.concurrent.CountDownLatch(workers)
    val executor = java.util.concurrent.Executors.newFixedThreadPool(workers)
    val outcomes = java.util.concurrent.ConcurrentLinkedQueue<DecorationStoreUpdate>()

    try {
      repeat(workers) { index ->
        val generation = (index + 1).toLong()
        executor.execute {
          ready.countDown()
          try {
            check(start.await(5, java.util.concurrent.TimeUnit.SECONDS))
            outcomes += store.replace(
              source(
                "concurrent-provider",
                generation,
                listOf(decoration("generation-$generation", generation, generation + 1L)),
              ),
            )
          } finally {
            finished.countDown()
          }
        }
      }

      assertTrue("provider workers did not become ready", ready.await(5, java.util.concurrent.TimeUnit.SECONDS))
      start.countDown()
      assertTrue("provider workers did not finish", finished.await(5, java.util.concurrent.TimeUnit.SECONDS))
      assertEquals(workers, outcomes.size)
      assertEquals(12L, store.snapshot().sources.single().generation)
      assertEquals(listOf("generation-12"), store.snapshot().entries.map { it.decoration.id })
    } finally {
      executor.shutdownNow()
      assertTrue("provider executor did not terminate", executor.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS))
    }
  }

  @Test
  fun rangeTransformerShiftsBeforeRangesAndUsesStableBoundaryAffinity() {
    val batch = batch(
      1,
      2,
      DecorationEditDelta(range(0, 0), range(0, 3)),
      DecorationEditDelta(range(10, 12), range(13, 14)),
    )
    val transformer = DecorationRangeTransformer()

    assertEquals(range(3, 8), transformer.transformRange(range(0, 5), batch))
    assertEquals(range(11, 13), transformer.transformRange(range(8, 10), batch))
    assertEquals(range(16, 20), transformer.transformRange(range(14, 18), batch))
    assertNull(transformer.transformRange(range(11, 15), batch))
  }

  @Test(expected = IllegalArgumentException::class)
  fun editBatchRejectsVersionGapsWithoutAnExactTransformChain() {
    batch(1, 3, DecorationEditDelta(range(4, 5), range(4, 5)))
  }

  @Test
  fun insertionAtDecorationStartMovesItButInsertionAtEndDoesNotExpandIt() {
    val transformer = DecorationRangeTransformer()
    val atStart = batch(1, 2, DecorationEditDelta(range(5, 5), range(5, 8)))
    val atEnd = batch(1, 2, DecorationEditDelta(range(10, 10), range(10, 13)))

    assertEquals(range(8, 13), transformer.transformRange(range(5, 10), atStart))
    assertEquals(range(5, 10), transformer.transformRange(range(5, 10), atEnd))
  }

  @Test
  fun invalidationRebasesUnaffectedDecorationsAndRequestsProviderRefresh() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    store.replace(
      source(
        "diagnostics",
        1,
        listOf(
          decoration("before", 0, 4),
          decoration("touched", 10, 15),
          decoration("after", 30, 35),
        ),
      ),
    )
    val coordinator = DecorationInvalidationCoordinator(store)

    val result = coordinator.onCommittedEdit(
      batch(1, 2, DecorationEditDelta(range(10, 15), range(10, 12))),
    )

    assertEquals(DocumentVersion(2), store.currentVersion)
    assertEquals(2, result.retainedDecorationCount)
    assertEquals(1, result.invalidatedDecorationCount)
    assertEquals(setOf("diagnostics"), result.sourcesRequiringRefresh)
    assertEquals(range(10, 12), result.dirtyRanges.single())
    val entries = store.snapshot().entries.associate { it.decoration.id to it.decoration }
    assertEquals(range(0, 4), entries["before"]!!.range)
    assertEquals(range(27, 32), entries["after"]!!.range)
    assertFalse(entries.containsKey("touched"))
  }

  @Test
  fun visibleQueryUsesHalfOpenRangesAndHonorsItsResultBudget() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    store.replace(
      source(
        "provider",
        1,
        listOf(
          decoration("left-edge", 0, 5),
          decoration("inside", 5, 8),
          decoration("right-edge", 10, 12),
        ),
      ),
    )
    val query = VisibleDecorationQuery()

    assertEquals(
      listOf("inside"),
      query.query(store.snapshot(), range(5, 10)).map { it.decoration.id },
    )
    assertEquals(1, query.query(store.snapshot(), range(0, 20), limit = 1).size)
  }

  @Test
  fun visibleQueryUsesPrefixMaximumIndexForLongSpanningRanges() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    store.replace(
      source(
        "provider",
        1,
        listOf(
          decoration("long-span", 0, 100),
          decoration("expired", 1, 3),
          decoration("visible", 50, 55),
          decoration("after", 90, 95),
        ),
      ),
    )

    assertEquals(
      setOf("long-span", "visible"),
      VisibleDecorationQuery().query(store.snapshot(), range(50, 60))
        .map { it.decoration.id }.toSet(),
    )
  }

  @Test
  fun mergerNamespacesProviderIdsAndCoalescesOnlyTouchingRanges() {
    val store = DecorationStore(documentId, DocumentVersion(1))
    store.replace(source("one", 1, listOf(decoration("same", 0, 2))))
    store.replace(source("two", 1, listOf(decoration("same", 2, 4))))

    val merged = DecorationMerger().merge(store.snapshot())
    assertEquals(2, merged.size)
    assertEquals(setOf("one", "two"), merged.map { it.sourceId }.toSet())
    assertEquals(
      listOf(range(0, 5), range(8, 9)),
      DecorationMerger.coalesceRanges(listOf(range(3, 5), range(0, 3), range(8, 9))),
    )
  }

  private fun source(
    sourceId: String,
    generation: Long,
    decorations: List<EditorDecoration>,
    version: Long = 1,
  ) = DecorationSourceSnapshot(
    sourceId = sourceId,
    documentId = documentId,
    documentVersion = DocumentVersion(version),
    generation = generation,
    decorations = decorations,
  )

  private fun decoration(
    id: String,
    start: Long,
    end: Long,
    version: Long = 1,
  ) = EditorDecoration(
    id = id,
    kind = DecorationKind.DIAGNOSTIC,
    range = range(start, end),
    documentVersion = DocumentVersion(version),
    priority = 10,
  )

  private fun batch(
    previous: Long,
    next: Long,
    vararg edits: DecorationEditDelta,
  ) = DecorationEditBatch(
    documentId = documentId,
    previousVersion = DocumentVersion(previous),
    newVersion = DocumentVersion(next),
    edits = edits.toList(),
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))
}
