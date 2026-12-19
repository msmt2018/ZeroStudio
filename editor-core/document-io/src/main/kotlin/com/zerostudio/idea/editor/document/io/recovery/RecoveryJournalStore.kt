package com.zerostudio.idea.editor.document.io.recovery

interface RecoveryJournalStore : AutoCloseable {
  suspend fun append(record: RecoveryRecord)
  suspend fun sync()
  suspend fun lastRecord(): RecoveryRecord?
  suspend fun forEachRecord(consumer: suspend (RecoveryRecord) -> Unit)
  suspend fun truncateAfter(sequence: Long)
  suspend fun delete()
  override fun close()
}