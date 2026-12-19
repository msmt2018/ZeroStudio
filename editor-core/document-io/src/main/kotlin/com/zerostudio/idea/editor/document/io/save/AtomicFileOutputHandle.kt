package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentOutputHandle
import com.zerostudio.idea.editor.document.io.api.DocumentProvider
import com.zerostudio.idea.editor.api.document.DocumentSource

class AtomicFileOutputHandle private constructor(
  private val delegate: DocumentOutputHandle,
) : DocumentOutputHandle by delegate {
  companion object {
    suspend fun open(provider: DocumentProvider, source: DocumentSource): AtomicFileOutputHandle {
      if (!provider.capabilities(source).supportsAtomicReplace()) {
        throw DocumentIoFailure.AtomicReplaceUnavailable(source.uri.toString())
      }
      return AtomicFileOutputHandle(provider.openOutput(source, requireAtomicReplace = true))
    }
  }
}