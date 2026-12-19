package com.zerostudio.idea.flow.event.editor.journal

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.identity.TransactionId
import com.zerostudio.idea.flow.event.editor.model.CommitOrigin
import com.zerostudio.idea.flow.event.editor.model.DocumentChange
import com.zerostudio.idea.flow.event.editor.model.TextByteRange
import com.zerostudio.idea.flow.event.editor.model.TextEditDescriptor
import com.zerostudio.idea.flow.event.editor.model.Utf8ByteLength
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcher
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatcherConfig
import com.zerostudio.idea.flow.event.editor.transaction.TransactionBatchingMode
import com.zerostudio.idea.flow.event.editor.api.CommittedDocumentTransactionSource
import com.zerostudio.idea.flow.event.editor.api.EditorEventAdapter
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamClosePolicy
import com.zerostudio.idea.flow.event.editor.transaction.CommittedTransactionInput
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

public class JournalIntegrityAndTransactionBatcherTest {
  @Test
  public fun journalDigestPreservesDistinctUnpairedSurrogateCodeUnits() {
    val highSurrogateA = change("\uD800")
    val highSurrogateB = change("\uD801")

    assertEquals(highSurrogateA.edits.single().insertedByteLength, highSurrogateB.edits.single().insertedByteLength)
    assertNotEquals(
      JournalIntegrity.compute(highSurrogateA).hexDigest,
      JournalIntegrity.compute(highSurrogateB).hexDigest,
    )
  }

  @Test
  public fun journalDigestIncludesEmbeddedNulTextWithoutUsingItAsASeparator() {
    val nulText = change("left\u0000right")
    val plainText = change("left")

    assertNotEquals(
      JournalIntegrity.compute(nulText).hexDigest,
      JournalIntegrity.compute(plainText).hexDigest,
    )
  }

  @Test
  public fun interactiveBatcherEmitsEveryCommittedTransactionImmediately() {
    val batcher = TransactionBatcher()

    val emitted = batcher.append(change("x"))

    assertEquals(1, emitted.size)
    assertEquals(1, emitted.single().changes.size)
    assertEquals(0, batcher.pendingTransactionCount)
  }

  @Test
  public fun bulkBatcherKeepsContiguousTransactionsUntilCountBudget() {
    val batcher = TransactionBatcher(
      TransactionBatcherConfig(
        mode = TransactionBatchingMode.BULK_BURST,
        maxTransactions = 2,
      ),
    )

    assertEquals(0, batcher.append(change("a", sequence = 1L, beforeRevision = 0L)).size)
    assertEquals(1, batcher.pendingTransactionCount)

    val emitted = batcher.append(change("b", sequence = 2L, beforeRevision = 1L))

    assertEquals(1, emitted.size)
    assertEquals(2, emitted.single().changes.size)
    assertEquals(0, batcher.pendingTransactionCount)
  }

  @Test
  public fun adapterDispatchesOneInteractiveCommitBeforeSourceCompletes() = runBlocking {
    val documentId = DocumentId("adapter-test-document")
    val input = CommittedTransactionInput(
      documentId = documentId,
      projectId = null,
      streamGeneration = StreamGeneration(1L),
      sequence = DocumentSequence(1L),
      beforeRevision = DocumentRevision(0L),
      afterRevision = DocumentRevision(1L),
      transactionId = TransactionId("adapter-test-transaction"),
      operationId = null,
      sourceEditorInstanceId = null,
      origin = CommitOrigin.USER,
      edits = listOf(
        TextEditDescriptor(
          range = TextByteRange(0L, 0L),
          insertedByteLength = 1L,
          inlineReplacement = "x",
        ),
      ),
      changedRangesAfterCommit = listOf(TextByteRange(0L, 1L)),
    )
    val stream = DocumentChangeStream(
      documentId = documentId,
      streamGeneration = StreamGeneration(1L),
      initialRevision = DocumentRevision(0L),
      initialSequence = DocumentSequence(0L),
    )
    val adapter = EditorEventAdapter(
      documentId = documentId,
      source = CommittedDocumentTransactionSource {
        flow {
          emit(input)
          awaitCancellation()
        }
      },
      dispatcher = DocumentChangeDispatcher(stream),
    )

    val job = adapter.start(this)
    try {
      withTimeout(1_000L) {
        stream.state.first { it.lastCommittedSequence == DocumentSequence(1L) }
      }
      assertEquals(DocumentRevision(1L), stream.state.value.lastCommittedRevision)
    } finally {
      job.cancelAndJoin()
      stream.close(DocumentStreamClosePolicy.IMMEDIATE)
    }
  }

  private fun change(
    text: String,
    sequence: Long = 1L,
    beforeRevision: Long = 0L,
  ): DocumentChange {
    val byteLength = Utf8ByteLength.count(text)
    return DocumentChange(
      documentId = DocumentId("journal-test-document"),
      projectId = null,
      streamGeneration = StreamGeneration(1L),
      sequence = DocumentSequence(sequence),
      beforeRevision = DocumentRevision(beforeRevision),
      afterRevision = DocumentRevision(beforeRevision + 1L),
      transactionId = TransactionId("journal-test-transaction-$sequence"),
      operationId = null,
      sourceEditorInstanceId = null,
      origin = CommitOrigin.USER,
      edits = listOf(
        TextEditDescriptor(
          range = TextByteRange(0L, 0L),
          insertedByteLength = byteLength,
          inlineReplacement = text,
        ),
      ),
      changedRangesAfterCommit = listOf(TextByteRange(0L, byteLength)),
    )
  }
}
