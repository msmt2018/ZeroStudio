package com.zerostudio.idea.editor.lsp.model

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditTransaction
import com.zerostudio.idea.editor.api.lsp.LspPositionMapper
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.eclipse.lsp4j.DidChangeTextDocumentParams
import org.eclipse.lsp4j.DidCloseTextDocumentParams
import org.eclipse.lsp4j.DidOpenTextDocumentParams
import org.eclipse.lsp4j.DidSaveTextDocumentParams
import org.eclipse.lsp4j.TextDocumentContentChangeEvent
import org.eclipse.lsp4j.TextDocumentItem
import org.eclipse.lsp4j.TextDocumentIdentifier
import org.eclipse.lsp4j.VersionedTextDocumentIdentifier
import org.eclipse.lsp4j.PositionEncodingKind

enum class LspDocumentSyncMode { NONE, FULL, INCREMENTAL }

sealed interface LspDocumentOpenPlan {
  data class Ready(val params: DidOpenTextDocumentParams) : LspDocumentOpenPlan
  data object NotRequired : LspDocumentOpenPlan
  data class Deferred(val reason: String) : LspDocumentOpenPlan
}

sealed interface LspDocumentChangePlan {
  data class Ready(val params: DidChangeTextDocumentParams) : LspDocumentChangePlan
  data class Deferred(val reason: String) : LspDocumentChangePlan
}

/**
 * Builds LSP4J document synchronization messages without making the LSP server the document owner.
 * Full-text synchronization is bounded; oversized documents remain local-first.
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

    // openClose is negotiated independently from change synchronization. The caller only invokes
    // this method when openClose=true, including the valid NONE + openClose combination.
    if (snapshot.byteLength > maxBytes) {
      return LspDocumentOpenPlan.Deferred(
        "Document is ${snapshot.byteLength} bytes; configured LSP full-sync limit is $maxBytes bytes",
      )
    }
    val protocolVersion = snapshot.version.value.toProtocolVersionOrNull()
      ?: return LspDocumentOpenPlan.Deferred("Document version exceeds the LSP integer version range")

    val chunk = snapshot.read(
      TextRange(TextOffset(0), TextOffset(snapshot.byteLength)),
    )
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
    mode: LspDocumentSyncMode,
    snapshotAfterEdit: DocumentSnapshot? = null,
    maxBytes: Long = 8L * 1024L * 1024L,
    positionEncoding: String = PositionEncodingKind.UTF16,
  ): LspDocumentChangePlan {
    require(transaction.expectedVersion == snapshotBeforeEdit.version) {
      "Transaction version does not match the source snapshot"
    }
    require(maxBytes > 0L)
    if (mode == LspDocumentSyncMode.NONE) {
      return LspDocumentChangePlan.Deferred("Language server negotiated no text document synchronization")
    }
    val newVersion = (transaction.expectedVersion.value + 1L).toProtocolVersionOrNull()
      ?: return LspDocumentChangePlan.Deferred("Document version exceeds the LSP integer version range")

    val changes = when (mode) {
      LspDocumentSyncMode.NONE -> return LspDocumentChangePlan.Deferred(
        "Language server negotiated no text document synchronization",
      )
      LspDocumentSyncMode.INCREMENTAL -> {
        val mapper = LspPositionMapper(snapshotBeforeEdit, positionEncoding)
        transaction.edits
          // LSP applies contentChanges sequentially; descending ranges preserve pre-edit coordinates.
          .sortedByDescending { it.range.start.byteOffset }
          .map { edit ->
            TextDocumentContentChangeEvent().apply {
              range = mapper.toLspRange(edit.range)
              text = edit.replacement
            }
          }
      }
      LspDocumentSyncMode.FULL -> {
        val after = snapshotAfterEdit
          ?: return LspDocumentChangePlan.Deferred("Full sync requires the post-edit document snapshot")
        if (after.version.value != transaction.expectedVersion.value + 1L) {
          return LspDocumentChangePlan.Deferred("Post-edit snapshot version does not match the transaction")
        }
        if (after.byteLength > maxBytes) {
          return LspDocumentChangePlan.Deferred(
            "Full-sync document exceeds the configured $maxBytes-byte limit",
          )
        }
        val chunk = after.read(TextRange(TextOffset(0), TextOffset(after.byteLength)))
        if (!chunk.isComplete) {
          return LspDocumentChangePlan.Deferred("Post-edit snapshot is not a complete bounded window")
        }
        listOf(TextDocumentContentChangeEvent().apply { text = chunk.text.toString() })
      }
    }

    val params = DidChangeTextDocumentParams().apply {
      textDocument = VersionedTextDocumentIdentifier().apply {
        this.uri = uri
        version = newVersion
      }
      contentChanges = changes
    }
    return LspDocumentChangePlan.Ready(params)
  }

  fun createDidSave(uri: String): DidSaveTextDocumentParams =
    DidSaveTextDocumentParams().apply {
      textDocument = TextDocumentIdentifier().apply { this.uri = uri }
    }

  fun createDidClose(uri: String): DidCloseTextDocumentParams =
    DidCloseTextDocumentParams().apply {
      textDocument = TextDocumentIdentifier().apply { this.uri = uri }
    }

  private fun Long.toProtocolVersionOrNull(): Int? =
    takeIf { it >= 0L && it <= Int.MAX_VALUE.toLong() }?.toInt()
}
