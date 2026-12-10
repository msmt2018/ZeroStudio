package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.model.DocumentId
import java.net.URI

/**
 * Resolves editor document identities to URIs visible to a language-server process.
 * Android SAF content URIs must not be assumed to be readable by a subprocess.
 */
interface LspDocumentUriMapper {
  fun toServerUri(documentId: DocumentId): URI?
  fun toDocumentId(serverUri: URI): DocumentId?
}
