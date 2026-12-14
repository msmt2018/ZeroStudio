package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FoldingPersistenceAdapterTest {
  private val documentId = DocumentId("persisted-document")

  @Test
  fun missingRecordUsesProviderDefaults() = runBlocking {
    val result = adapter(FakeStore()).load(snapshot(
      region("default", 0, 10, collapsed = true), region("expanded", 10, 20),
    ))
    assertEquals(FoldingPersistenceLoadStatus.MISSING, result.status)
    assertEquals(setOf("default"), result.state.collapsedRegionIds)
  }

  @Test
  fun fullSnapshotPrunesRemovedIdsAndPreservesExplicitExpansion() = runBlocking {
    val store = FakeStore()
    val adapter = adapter(store)
    val original = snapshot(
      region("collapsed", 0, 10),
      region("expanded", 10, 20, collapsed = true),
      region("removed", 20, 30),
    )
    adapter.save(original, FoldingState(documentId, original.documentVersion, setOf("collapsed")))
    val next = snapshot(region("collapsed", 0, 10), region("expanded", 10, 20, collapsed = true))
    val restored = adapter.load(next)
    assertEquals(FoldingPersistenceLoadStatus.LOADED, restored.status)
    assertEquals(setOf("collapsed"), restored.state.collapsedRegionIds)
  }

  @Test
  fun partialSaveRetainsKnownIdsOutsideTheCurrentProviderRange() = runBlocking {
    val store = FakeStore()
    val adapter = adapter(store)
    val full = snapshot(region("outside", 100, 120), region("inside", 0, 20))
    adapter.save(full, FoldingState(documentId, full.documentVersion, setOf("outside")))
    val partial = FoldingSnapshot(
      documentId, DocumentVersion(2L), listOf(region("new", 0, 20, collapsed = true)),
      computedRange = range(0, 50), isComplete = false,
    )
    adapter.save(partial, FoldingState(documentId, partial.documentVersion, setOf("outside", "new")))
    val restored = adapter.load(FoldingSnapshot(
      documentId, DocumentVersion(3L), listOf(region("new", 0, 20)),
      computedRange = range(0, 50), isComplete = false,
    ))
    assertEquals(FoldingPersistenceLoadStatus.LOADED, restored.status)
    assertEquals(setOf("outside", "new"), restored.state.collapsedRegionIds)
  }

  @Test
  fun corruptRecordIsReportedWithoutDeletingUserData() = runBlocking {
    val store = FakeStore().apply { records[documentId] = byteArrayOf(1, 2, 3) }
    val result = adapter(store).load(snapshot(region("fold", 0, 10)))
    assertEquals(FoldingPersistenceLoadStatus.CORRUPT, result.status)
    assertTrue(store.records.containsKey(documentId))
  }

  @Test
  fun saveRejectsMismatchedDocumentVersion() = runBlocking {
    val current = snapshot(region("fold", 0, 10))
    val error = runCatching {
      adapter(FakeStore()).save(
        current,
        FoldingState(documentId, DocumentVersion(9L), setOf("fold")),
      )
    }.exceptionOrNull()
    assertTrue(error is IllegalArgumentException)
  }

  private fun adapter(store: FakeStore) = FoldingPersistenceAdapter(store)
  private fun snapshot(vararg regions: FoldRegion) =
    FoldingSnapshot(documentId, DocumentVersion(1L), regions.toList())
  private fun region(id: String, start: Long, end: Long, collapsed: Boolean = false) =
    FoldRegion(id, range(start, end), collapsedByDefault = collapsed)
  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))

  private class FakeStore : FoldingPersistenceStore {
    val records = HashMap<DocumentId, ByteArray>()
    override suspend fun read(documentId: DocumentId): ByteArray? = records[documentId]?.copyOf()
    override suspend fun write(documentId: DocumentId, encodedRecord: ByteArray) {
      records[documentId] = encodedRecord.copyOf()
    }
    override suspend fun delete(documentId: DocumentId) { records.remove(documentId) }
  }
}
