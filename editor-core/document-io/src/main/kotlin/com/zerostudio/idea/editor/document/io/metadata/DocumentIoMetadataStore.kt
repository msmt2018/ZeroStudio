package com.zerostudio.idea.editor.document.io.metadata

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import java.util.concurrent.ConcurrentHashMap

class DocumentIoMetadataStore {
  private val values = ConcurrentHashMap<DocumentId, DocumentInitialMetadata>()

  fun put(documentId: DocumentId, metadata: DocumentInitialMetadata) {
    values[documentId] = metadata
  }

  fun get(documentId: DocumentId): DocumentInitialMetadata? = values[documentId]

  fun update(documentId: DocumentId, transform: (DocumentInitialMetadata) -> DocumentInitialMetadata): Boolean {
    var updated = false
    values.computeIfPresent(documentId) { _, current ->
      updated = true
      transform(current)
    }
    return updated
  }

  fun remove(documentId: DocumentId): DocumentInitialMetadata? = values.remove(documentId)
  fun clear() = values.clear()
}