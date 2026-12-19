package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.lsp.LspDocumentUriMapper
import com.zerostudio.idea.editor.api.lsp.LspSession
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.lsp.model.LspDocumentChangePlan
import com.zerostudio.idea.editor.lsp.model.LspDocumentOpenPlan
import com.zerostudio.idea.editor.lsp.model.LspDocumentSyncAdapter
import com.zerostudio.idea.editor.lsp.model.LspDocumentSyncSettings
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends negotiated document lifecycle notifications through LSP4J TextDocumentService.
 * The editor document remains authoritative; this class only mirrors bounded snapshots/changes.
 */
class LspDocumentSyncCoordinator(
  private val session: LspSession,
  private val uriMapper: LspDocumentUriMapper,
  private val maxDocumentSyncBytes: Long,
  private val syncSettings: LspDocumentSyncSettings,
) {
  private val server: LanguageServer
    get() = session.connection.server

  /** Read directly from the initialized session; no independent encoding default is possible. */
  private val positionEncoding: String
    get() = session.positionEncoding

  private val openedDocuments = ConcurrentHashMap.newKeySet<String>()

  init {
    require(maxDocumentSyncBytes > 0L)
  }

  suspend fun open(
    documentId: DocumentId,
    languageId: String,
    snapshot: DocumentSnapshot,
  ): LspDocumentOpenPlan {
    val uri = uriMapper.toServerUri(documentId)?.toString()
      ?: return LspDocumentOpenPlan.Deferred("Document has no URI accessible to this language server")
    if (!syncSettings.openClose) {
      check(openedDocuments.add(uri)) { "Document is already open in this LSP session: $uri" }
      return LspDocumentOpenPlan.NotRequired
    }
    val plan = LspDocumentSyncAdapter.createDidOpen(
      uri = uri,
      languageId = languageId,
      snapshot = snapshot,
      maxBytes = maxDocumentSyncBytes,
    )
    if (plan is LspDocumentOpenPlan.Ready) {
      check(openedDocuments.add(uri)) { "Document is already open in this LSP session: $uri" }
      server.textDocumentService.didOpen(plan.params)
    }
    return plan
  }

  suspend fun change(
    documentId: DocumentId,
    transaction: EditTransaction,
    snapshotBeforeEdit: DocumentSnapshot,
    snapshotAfterEdit: DocumentSnapshot? = null,
  ): LspDocumentChangePlan {
    val uri = uriMapper.toServerUri(documentId)?.toString()
      ?: return LspDocumentChangePlan.Deferred("Document has no URI accessible to this language server")
    if (uri !in openedDocuments) {
      return LspDocumentChangePlan.Deferred("Document was not opened in this LSP session: $uri")
    }
    val plan = LspDocumentSyncAdapter.createDidChange(
      uri = uri,
      transaction = transaction,
      snapshotBeforeEdit = snapshotBeforeEdit,
      mode = syncSettings.mode,
      snapshotAfterEdit = snapshotAfterEdit,
      maxBytes = maxDocumentSyncBytes,
      positionEncoding = positionEncoding,
    )
    if (plan is LspDocumentChangePlan.Ready) {
      server.textDocumentService.didChange(plan.params)
    }
    return plan
  }

  fun save(documentId: DocumentId) {
    if (!syncSettings.supportsSaveNotification) return
    val uri = uriMapper.toServerUri(documentId)?.toString() ?: return
    if (uri in openedDocuments) {
      server.textDocumentService.didSave(LspDocumentSyncAdapter.createDidSave(uri))
    }
  }

  fun close(documentId: DocumentId) {
    val uri = uriMapper.toServerUri(documentId)?.toString() ?: return
    if (openedDocuments.remove(uri) && syncSettings.openClose) {
      server.textDocumentService.didClose(LspDocumentSyncAdapter.createDidClose(uri))
    }
  }

  fun closeAll() {
    openedDocuments.toList().forEach { uri ->
      if (openedDocuments.remove(uri) && syncSettings.openClose) {
        server.textDocumentService.didClose(LspDocumentSyncAdapter.createDidClose(uri))
      }
    }
  }
}
