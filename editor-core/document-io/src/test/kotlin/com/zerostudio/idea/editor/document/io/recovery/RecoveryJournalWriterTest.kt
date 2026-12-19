package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.*
import kotlinx.coroutines.*
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryJournalWriterTest {
  @Test fun appendsInQueueOrderAndFlushes() = runBlocking {
    val store = MemoryStore()
    val writer = RecoveryJournalWriter(this, store, queueCapacity = 4, groupCommitSize = 2)
    assertEquals(true, writer.offer(record(1)))
    assertEquals(true, writer.offer(record(2)))
    writer.flush()
    assertEquals(listOf(1L, 2L), store.records.map { it.sequence })
    writer.closeAndDrain()
  }


  @Test fun clearsOnlyWhenJournalTailMatchesDurablySavedVersion() = runBlocking {
    val store = MemoryStore()
    val writer = RecoveryJournalWriter(this, store)
    writer.offer(record(1))
    writer.flush()
    assertEquals(false, writer.clearIfVersion(DocumentVersion(0)))
    assertEquals(true, writer.clearIfVersion(DocumentVersion(1)))
    assertEquals(0, store.records.size)
    writer.offer(record(2))
    writer.flush()
    assertEquals(listOf(2L), store.records.map { it.sequence })
    writer.closeAndDrain()
  }

  private fun record(sequence: Long) = RecoveryRecord(
    DocumentId("doc"), "memory:doc", null, sequence, "tx$sequence",
    DocumentVersion(sequence - 1), DocumentVersion(sequence), EditOrigin.USER,
    listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), "x")),
  )

  private class MemoryStore : RecoveryJournalStore {
    val records = mutableListOf<RecoveryRecord>()
    override suspend fun append(record: RecoveryRecord) { records += record }
    override suspend fun sync() = Unit
    override suspend fun lastRecord() = records.lastOrNull()
    override suspend fun forEachRecord(consumer: suspend (RecoveryRecord) -> Unit) { records.forEach { consumer(it) } }
    override suspend fun truncateAfter(sequence: Long) = Unit
    override suspend fun delete() { records.clear() }
    override fun close() = Unit
  }
}