package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.api.document.CommittedDocumentTransactionSubscription
import com.zerostudio.idea.editor.api.document.DocumentLifecycleController
import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.document.io.external.ExternalChangeSource
import com.zerostudio.idea.editor.document.io.external.ExternalChangeSourceRegistry
import com.zerostudio.idea.editor.document.io.recovery.RecoveryCheckpoint
import com.zerostudio.idea.editor.document.io.recovery.RecoveryCheckpointStore
import com.zerostudio.idea.editor.document.io.recovery.RecoveryCoordinator
import com.zerostudio.idea.editor.document.io.recovery.RecoveryJournalStore
import com.zerostudio.idea.editor.document.io.recovery.RecoveryReplayEngine
import com.zerostudio.idea.editor.document.io.recovery.RecoveryStartupEntry
import com.zerostudio.idea.editor.document.io.recovery.RecoveryStartupScanner

/** Host-owned registrations; atomic storage replacement and UI decisions remain host concerns. */
class DocumentIoHostBinding(
  val lifecycle: DocumentLifecycleController,
  private val recoveryCoordinator: RecoveryCoordinator?,
  private val externalSources: ExternalChangeSourceRegistry,
  private val startupScanner: RecoveryStartupScanner? = null,
  private val onStartupRecovery: suspend (List<RecoveryStartupEntry>) -> Unit = {},
  private val restoreCheckpoint: suspend (EditorDocument, RecoveryCheckpoint) -> Boolean = { _, _ -> false },
) : AutoCloseable {
  private val subscriptions = LinkedHashMap<String, CommittedDocumentTransactionSubscription>()
  private val attachedDocuments = LinkedHashSet<String>()

  @Synchronized
  fun attachDocument(document: EditorDocument): Boolean {
    if (!attachedDocuments.add(document.id.value)) return false
    try {
      recoveryCoordinator?.attach(document)?.let { subscriptions[document.id.value] = it }
      return true
    } catch (failure: Throwable) {
      attachedDocuments.remove(document.id.value)
      throw failure
    }
  }

  suspend fun scanStartupRecovery(): List<RecoveryStartupEntry> {
    val entries = startupScanner?.scan().orEmpty()
    onStartupRecovery(entries)
    return entries
  }

  fun createRecoveryReplayEngine(
    checkpointStore: RecoveryCheckpointStore?,
  ): RecoveryReplayEngine = RecoveryReplayEngine(
    checkpointStore = checkpointStore,
    restoreCheckpoint = restoreCheckpoint,
  )

  fun registerExternalSource(
    document: EditorDocument,
    sourceId: String,
    source: ExternalChangeSource,
    onChanged: () -> Unit,
  ) {
    externalSources.register(document.id, sourceId, source, onChanged)
  }

  fun unregisterExternalSource(document: EditorDocument, sourceId: String): Boolean =
    externalSources.unregister(document.id, sourceId)

  @Synchronized
  fun detachDocument(document: EditorDocument) {
    subscriptions.remove(document.id.value)?.close()
    attachedDocuments.remove(document.id.value)
    externalSources.unregisterDocument(document.id)
  }

  @Synchronized
  override fun close() {
    subscriptions.values.forEach { runCatching { it.close() } }
    subscriptions.clear()
    attachedDocuments.clear()
    externalSources.close()
  }
}
