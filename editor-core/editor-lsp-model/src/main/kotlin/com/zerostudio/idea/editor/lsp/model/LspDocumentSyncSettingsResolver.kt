package com.zerostudio.idea.editor.lsp.model

import org.eclipse.lsp4j.ServerCapabilities
import org.eclipse.lsp4j.TextDocumentSyncKind

data class LspDocumentSyncSettings(
  val mode: LspDocumentSyncMode,
  val openClose: Boolean,
  val supportsSaveNotification: Boolean,
)

/** Resolves the negotiated document sync settings from the official LSP4J ServerCapabilities. */
object LspDocumentSyncSettingsResolver {
  fun resolve(capabilities: ServerCapabilities): LspDocumentSyncSettings {
    val sync = capabilities.textDocumentSync
      ?: return LspDocumentSyncSettings(LspDocumentSyncMode.NONE, false, false)

    if (sync.isLeft) {
      val mode = sync.left.toEditorMode()
      // The legacy TextDocumentSyncKind form predates the openClose/save option flags.
      return LspDocumentSyncSettings(
        mode = mode,
        openClose = mode != LspDocumentSyncMode.NONE,
        supportsSaveNotification = false,
      )
    }

    val options = sync.right
      ?: return LspDocumentSyncSettings(LspDocumentSyncMode.NONE, false, false)
    val mode = (options.change ?: TextDocumentSyncKind.None).toEditorMode()
    val save = options.save?.let { saveOption ->
      if (saveOption.isLeft) saveOption.left == true else saveOption.right != null
    } ?: false

    return LspDocumentSyncSettings(
      mode = mode,
      openClose = options.openClose == true,
      supportsSaveNotification = save,
    )
  }

  private fun TextDocumentSyncKind.toEditorMode(): LspDocumentSyncMode = when (this) {
    TextDocumentSyncKind.Full -> LspDocumentSyncMode.FULL
    TextDocumentSyncKind.Incremental -> LspDocumentSyncMode.INCREMENTAL
    TextDocumentSyncKind.None -> LspDocumentSyncMode.NONE
  }
}
