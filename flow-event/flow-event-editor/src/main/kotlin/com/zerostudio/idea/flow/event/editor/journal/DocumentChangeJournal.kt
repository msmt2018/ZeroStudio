package com.zerostudio.idea.flow.event.editor.journal
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.model.*
import java.time.Clock
import java.util.ArrayDeque
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
public interface DocumentChangeJournal {
 suspend fun append(change: DocumentChange): JournalEntry
 suspend fun readAfter(cursor: JournalCursor, limit: Int): JournalReadResult
 suspend fun currentCursor(): JournalCursor
 sealed interface JournalReadResult {
  data class Entries(val entries: List<JournalEntry>, val cursor: JournalCursor) : JournalReadResult
  data class Gap(val requested: JournalCursor, val earliestAvailable: DocumentCursor) : JournalReadResult
 }
}
/** Process-local journal with strict continuity and explicit retention gaps; not crash-durable. */
public class InMemoryChangeJournal(
 private val documentId: DocumentId, initial: DocumentCursor = DocumentCursor.Initial,
 private val retention: JournalRetentionPolicy = JournalRetentionPolicy(4_096),
 private val clock: Clock = Clock.systemUTC(),
) : DocumentChangeJournal {
 private val mutex = Mutex()
 private val entries = ArrayDeque<JournalEntry>()
 private var cursor = initial
 override suspend fun append(change: DocumentChange): JournalEntry = mutex.withLock {
  require(change.documentId == documentId)
  require(change.sequence == cursor.sequence.next()) { "Journal sequence must be contiguous" }
  require(change.beforeRevision == cursor.revision) { "Journal revision must be contiguous" }
  val entry = JournalEntry(change, clock.instant())
  entries.addLast(entry); cursor = DocumentCursor(change.afterRevision, change.sequence)
  while (entries.size > retention.maxEntries) entries.removeFirst()
  entry
 }
 override suspend fun readAfter(cursor: JournalCursor, limit: Int): DocumentChangeJournal.JournalReadResult = mutex.withLock {
  require(limit > 0)
  val requested = cursor.documentCursor
  val first = entries.peekFirst()
  val earliest = first?.change?.let { DocumentCursor(it.beforeRevision, DocumentSequence(it.sequence.value - 1L)) } ?: this.cursor
  if (requested.sequence > this.cursor.sequence ||
   (first != null && requested.sequence.value < first.change.sequence.value - 1L) ||
   (requested.sequence == this.cursor.sequence && requested.revision != this.cursor.revision)) {
   return@withLock DocumentChangeJournal.JournalReadResult.Gap(cursor, earliest)
  }
  val selected = entries.asSequence().filter { it.change.sequence > requested.sequence }.take(limit).toList()
  val next = selected.lastOrNull()?.change?.let { JournalCursor(DocumentCursor(it.afterRevision, it.sequence)) } ?: cursor
  DocumentChangeJournal.JournalReadResult.Entries(selected, next)
 }
 override suspend fun currentCursor(): JournalCursor = mutex.withLock { JournalCursor(cursor) }
}