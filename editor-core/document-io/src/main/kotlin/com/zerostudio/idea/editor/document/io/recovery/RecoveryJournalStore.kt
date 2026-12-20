package com.zerostudio.idea.editor.document.io.recovery

interface RecoveryJournalStore : AutoCloseable {
  suspend fun append(record: RecoveryRecord)
  suspend fun sync()
  /** Byte offset after the last valid frame, or null when unavailable. */
  suspend fun validPrefixBytes(): Long? = null
  suspend fun lastRecord(): RecoveryRecord?
  suspend fun forEachRecord(consumer: suspend (RecoveryRecord) -> Unit)
  suspend fun truncateAfter(sequence: Long)
  suspend fun delete()
  override fun close()
}