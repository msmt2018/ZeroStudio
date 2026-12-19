package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.TestDocumentFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RecoveryReplayEngineTest {
  @Test fun replaysOnlyExpectedVersionTransactions() = runBlocking {
    val document = TestDocumentFactory.create("replay-doc")
    val record = RecoveryRecord(
      document.id, "memory:doc", null, 1, "tx1",
      DocumentVersion(0), DocumentVersion(1), EditOrigin.USER,
      listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), "recovered")),
    )
    val result = RecoveryReplayEngine().replay(MemoryStore(listOf(record)), document)
    assertEquals(1L, result.appliedRecords)
    assertEquals(1L, result.recoveredVersion)
    assertEquals(null, result.stoppedReason)
    document.close()
  }

  private class MemoryStore(private val records: List<RecoveryRecord>) : RecoveryJournalStore {
    override suspend fun append(record: RecoveryRecord) = Unit
    override suspend fun sync() = Unit
    override suspend fun lastRecord() = records.lastOrNull()
    override suspend fun forEachRecord(consumer: suspend (RecoveryRecord) -> Unit) { records.forEach { consumer(it) } }
    override suspend fun truncateAfter(sequence: Long) = Unit
    override suspend fun delete() = Unit
    override fun close() = Unit
  }
}