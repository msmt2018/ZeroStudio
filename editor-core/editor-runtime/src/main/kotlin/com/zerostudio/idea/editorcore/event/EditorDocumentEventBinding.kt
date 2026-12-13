package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.DocumentChangeListener
import com.zerostudio.idea.editor.api.document.DocumentChangeSubscription
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.flow.event.core.delivery.DeliveryResult
import com.zerostudio.idea.flow.event.core.model.ScopeId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Connects an authoritative EditorDocument's post-commit listener to the shared editor event topic.
 *
 * EditorDocument guarantees that listeners are notified after the state transition commits and
 * outside its mutation lock. This binding publishes only the committed document identity, version
 * and changed ranges; it never reads or retains document text/snapshots.
 *
 * The Flow Event core's tryPublish result is always surfaced. A non-Accepted result is not an
 * acknowledgement and must be handled by the owner (typically by scheduling a versioned resync).
 */
class EditorDocumentEventBinding(
  document: EditorDocument,
  private val hub: EditorEventHub,
  private val scopeId: ScopeId = EditorEventScopes.document(document.id),
  private val onDeliveryResult: (DeliveryResult) -> Unit,
  private val onFailure: (Exception) -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  private val listener: DocumentChangeSubscription

  init {
    listener = document.addChangeListener(DocumentChangeListener { change ->
      if (!closed.get()) {
        try {
          val event = EditorDomainEvent.DocumentChanged(
            documentId = change.documentId,
            documentVersion = change.newVersion,
            changedRanges = change.changedRanges,
          )
          onDeliveryResult(hub.tryPublish(event, scopeId))
        } catch (failure: Exception) {
          onFailure(failure)
        }
      }
    })
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) {
      listener.close()
    }
  }
}
