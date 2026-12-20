package com.zerostudio.idea.editor.document.io.load

import com.zerostudio.idea.editor.document.io.api.DocumentIoFailure
import com.zerostudio.idea.editor.document.io.api.DocumentProvider
import com.zerostudio.idea.editor.api.document.DocumentSource

/** Rejects an open whose provider resource changed while bytes were being decoded. */
class DocumentOpenConsistencyGuard {
  suspend fun verify(
    provider: DocumentProvider,
    source: DocumentSource,
    opened: com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata,
  ) {
    val observed = provider.metadata(source)
    val revisionKnown = opened.providerRevision != null && observed.providerRevision != null
    val changed = when {
      revisionKnown -> opened.providerRevision != observed.providerRevision
      opened.byteLength != null && observed.byteLength != null &&
        opened.byteLength != observed.byteLength -> true
      opened.modifiedAtMillis != null && observed.modifiedAtMillis != null &&
        opened.modifiedAtMillis != observed.modifiedAtMillis -> true
      else -> false
    }
    if (changed) throw DocumentIoFailure.SourceChangedDuringOpen(
      "Source resource changed while it was being opened",
    )
  }
}