package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.CommittedDocumentTransaction
import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.metadata.DocumentIoMetadataStore
import java.util.concurrent.atomic.AtomicLong

class RecoveryCoordinator(
  private val writer: RecoveryJournalWriter,
  private val metadataStore: DocumentIoMetadataStore,
  private val initialSequence: (documentId: String) -> Long = { 0L },
  private val onDurabilityFailure: (documentId: String, transaction: CommittedDocumentTransaction) -> Unit = { _, _ -> },
) {
  fun attach(document: EditorDocument): CommittedDocumentTransactionSubscription {
    val metadata = metadataStore.get(document.id)
      ?: throw IllegalStateException("Document I/O metadata is unavailable for recovery")
    val sequence = AtomicLong(initialSequence(document.id.value).also { require(it >= 0L) })
    return document.addCommittedTransactionListener { transaction ->
      val next = sequence.incrementAndGet()
      if (transaction.isFullReplacement) {
        // The transaction API does not carry the replacement payload. Never append an unreplayable
        // marker; report the durability gap so the host can schedule an exact-version checkpoint.
        onDurabilityFailure(document.id.value, transaction)
        return@addCommittedTransactionListener
      }
      val record = RecoveryRecord(
        documentId = transaction.documentId,
        sourceUri = metadata.resource.uri.toString(),
        sourceBaseRevision = metadata.resource.providerRevision,
        sequence = next,
        transactionId = transaction.transactionId,
        baseVersion = transaction.previousVersion,
        resultVersion = transaction.newVersion,
        origin = transaction.origin,
        edits = transaction.edits,
      )
      if (!writer.offer(record)) onDurabilityFailure(document.id.value, transaction)
    }
  }
}