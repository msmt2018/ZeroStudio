package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RecoveryIntegrityValidatorTest {
  @Test fun detectsMissingSequence() = runBlocking {
    val store = MemoryStore(listOf(record(1, 0), record(3, 2)))
    val result = RecoveryIntegrityValidator().validate(store)
    assertFalse(result.isValid)
    assertEquals(1L, result.lastValidSequence)
  }

  private fun record(sequence: Long, base: Long) = RecoveryRecord(
    DocumentId("doc"), "memory:doc", null, sequence, "tx$sequence",
    DocumentVersion(base), DocumentVersion(base + 1), EditOrigin.USER,
    listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), sequence.toString())),
  )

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