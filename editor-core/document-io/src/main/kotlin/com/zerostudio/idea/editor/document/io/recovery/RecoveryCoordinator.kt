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
      val currentMetadata = metadataStore.get(document.id) ?: metadata
      val next = sequence.incrementAndGet()
      if (transaction.isFullReplacement) {
        val snapshot = runCatching { document.snapshot() }.getOrNull()
        if (snapshot == null || snapshot.version != transaction.newVersion) {
          snapshot?.close()
          onDurabilityFailure(document.id.value, transaction)
          return@addCommittedTransactionListener
        }
        val request = RecoveryCheckpointRequest(
          snapshot = snapshot,
          metadata = currentMetadata,
          sequence = next,
          sourceUri = currentMetadata.resource.uri.toString(),
          transactionId = transaction.transactionId,
          baseVersion = transaction.previousVersion,
          resultVersion = transaction.newVersion,
          origin = transaction.origin,
        )
        if (!writer.offerFullReplacement(request)) {
          snapshot.close()
          onDurabilityFailure(document.id.value, transaction)
        }
        return@addCommittedTransactionListener
      }
      val record = RecoveryRecord(
        documentId = transaction.documentId,
        sourceUri = currentMetadata.resource.uri.toString(),
        sourceBaseRevision = currentMetadata.resource.providerRevision,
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