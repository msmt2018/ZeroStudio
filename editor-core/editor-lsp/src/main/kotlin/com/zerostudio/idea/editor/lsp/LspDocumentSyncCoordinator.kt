package com.zerostudio.idea.editor.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.lsp.LspDocumentUriMapper
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.lsp.model.LspDocumentOpenPlan
import com.zerostudio.idea.editor.lsp.model.LspDocumentSyncAdapter
import org.eclipse.lsp4j.services.LanguageServer
import java.util.concurrent.ConcurrentHashMap

/**
 * Sends document lifecycle notifications through LSP4J's TextDocumentService.
 * The editor document remains authoritative; this class only mirrors bounded snapshots/changes.
 */
class LspDocumentSyncCoordinator(
  private val server: LanguageServer,
  private val uriMapper: LspDocumentUriMapper,
  private val maxDocumentSyncBytes: Long,
) {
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
  ) {
    val uri = uriMapper.toServerUri(documentId)?.toString()
      ?: error("Document has no URI accessible to this language server")
    check(uri in openedDocuments) { "Document was not opened in this LSP session: $uri" }
    val params = LspDocumentSyncAdapter.createDidChange(
      uri = uri,
      transaction = transaction,
      snapshotBeforeEdit = snapshotBeforeEdit,
    )
    server.textDocumentService.didChange(params)
  }

  fun save(documentId: DocumentId) {
    val uri = uriMapper.toServerUri(documentId)?.toString() ?: return
    if (uri in openedDocuments) {
      server.textDocumentService.didSave(LspDocumentSyncAdapter.createDidSave(uri))
    }
  }

  fun close(documentId: DocumentId) {
    val uri = uriMapper.toServerUri(documentId)?.toString() ?: return
    if (openedDocuments.remove(uri)) {
      server.textDocumentService.didClose(LspDocumentSyncAdapter.createDidClose(uri))
    }
  }

  fun closeAll() {
    openedDocuments.toList().forEach { uri ->
      if (openedDocuments.remove(uri)) {
        server.textDocumentService.didClose(LspDocumentSyncAdapter.createDidClose(uri))
      }
    }
  }
}
