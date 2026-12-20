package com.zerostudio.idea.editor.document.io.api

import com.zerostudio.idea.editor.api.document.DocumentSource

interface DocumentProvider {
  val id: String
  fun supports(source: DocumentSource): Boolean
  fun capabilities(source: DocumentSource): DocumentProviderCapabilities
  suspend fun metadata(source: DocumentSource): DocumentResourceMetadata
  suspend fun openInput(source: DocumentSource): DocumentInputHandle
  suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle
}