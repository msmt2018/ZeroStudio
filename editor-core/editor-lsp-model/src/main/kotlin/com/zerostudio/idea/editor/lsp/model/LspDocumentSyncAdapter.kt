package com.zerostudio.idea.editor.lsp.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.lsp.LspPositionMapper
import com.zerostudio.idea.editor.api.model.TextRange
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier

sealed interface LspDocumentOpenPlan {
  data class Ready(val params: DidOpenTextDocumentParams) : LspDocumentOpenPlan
  data class Deferred(val reason: String) : LspDocumentOpenPlan
}

/**
 * Builds LSP4J document synchronization messages without making the LSP server the document owner.
 * Full-text didOpen is explicitly bounded; oversized documents remain local-first.
 */
object LspDocumentSyncAdapter {
  suspend fun createDidOpen(
    uri: String,
    languageId: String,
    snapshot: DocumentSnapshot,
    maxBytes: Long,
  ): LspDocumentOpenPlan {
    require(uri.isNotBlank())
    require(languageId.isNotBlank())
    require(maxBytes > 0L)

    if (snapshot.byteLength > maxBytes) {
      return LspDocumentOpenPlan.Deferred(
        "Document is ${snapshot.byteLength} bytes; configured LSP full-sync limit is $maxBytes bytes",
      )
    }
    val protocolVersion = snapshot.version.value.toProtocolVersionOrNull()
      ?: return LspDocumentOpenPlan.Deferred("Document version exceeds the LSP integer version range")

    val chunk = snapshot.read(TextRange(com.zerostudio.idea.editor.api.model.TextOffset(0), com.zerostudio.idea.editor.api.model.TextOffset(snapshot.byteLength)))
    if (!chunk.isComplete) {
      return LspDocumentOpenPlan.Deferred("Snapshot did not provide a complete bounded text window")
    }

    val item = TextDocumentItem().apply {
      this.uri = uri
      this.languageId = languageId
      this.version = protocolVersion
      this.text = chunk.text.toString()
    }
    val params = DidOpenTextDocumentParams().apply {
      textDocument = item
    }
    return LspDocumentOpenPlan.Ready(params)
  }

  suspend fun createDidChange(
    uri: String,
    transaction: EditTransaction,
    snapshotBeforeEdit: DocumentSnapshot,
  ): DidChangeTextDocumentParams {
    require(transaction.expectedVersion == snapshotBeforeEdit.version) {
      "Transaction version does not match the source snapshot"
    }
    val newVersion = (transaction.expectedVersion.value + 1L).toProtocolVersionOrNull()
      ?: throw IllegalArgumentException("Document version exceeds the LSP integer version range")
    val mapper = LspPositionMapper(snapshotBeforeEdit)

    // LSP applies contentChanges sequentially. Descending ranges keep all positions anchored
    // to the same pre-edit snapshot without having to synthesize intermediate snapshots.
    val changes = transaction.edits
      .sortedByDescending { it.range.start.byteOffset }
      .map { edit ->
        TextDocumentContentChangeEvent().apply {
          range = mapper.toLspRange(edit.range)
          text = edit.replacement
        }
      }

    return DidChangeTextDocumentParams().apply {
      textDocument = VersionedTextDocumentIdentifier().apply {
        this.uri = uri
        version = newVersion
      }
      contentChanges = changes
    }
  }

  fun createDidSave(uri: String): DidSaveTextDocumentParams =
    DidSaveTextDocumentParams().apply {
      text = null
      textDocument = org.eclipse.lsp4j.TextDocumentIdentifier().apply { this.uri = uri }
    }

  fun createDidClose(uri: String): DidCloseTextDocumentParams =
    DidCloseTextDocumentParams().apply {
      textDocument = org.eclipse.lsp4j.TextDocumentIdentifier().apply { this.uri = uri }
    }

  private fun Long.toProtocolVersionOrNull(): Int? =
    takeIf { it >= 0L && it <= Int.MAX_VALUE.toLong() }?.toInt()
}
