package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.DocumentLifecycleController
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.external.ExternalChangeSourceRegistry
import com.zerostudio.idea.editor.document.io.recovery.RecoveryCoordinator

/**
 * Explicit host-owned registrations. The host remains responsible for implementing the
 * atomic reload callback and for presenting recovery/conflict decisions.
 */
class DocumentIoHostBinding(
  val lifecycle: DocumentLifecycleController,
  private val recoveryCoordinator: RecoveryCoordinator?,
  private val externalSources: ExternalChangeSourceRegistry,
) : AutoCloseable {
  private val subscriptions = LinkedHashMap<String, CommittedDocumentTransactionSubscription>()

  @Synchronized
  fun attachDocument(document: EditorDocument): Boolean {
    if (subscriptions.containsKey(document.id.value)) return false
    val subscription = recoveryCoordinator?.attach(document)
    if (subscription != null) subscriptions[document.id.value] = subscription
    return true
  }

  @Synchronized
  fun detachDocument(document: EditorDocument) {
    subscriptions.remove(document.id.value)?.close()
    externalSources.unregisterDocument(document.id)
  }

  @Synchronized
  override fun close() {
    subscriptions.values.forEach { it.close() }
    subscriptions.clear()
    externalSources.close()
  }
}