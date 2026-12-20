package com.zerostudio.idea.editor.document.io.metadata

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import java.util.LinkedHashMap

/** Bounded metadata side store; it never owns document text or snapshots. */
class DocumentIoMetadataStore(private val maximumEntries: Int = 512) {
  private val lock = Any()
  private val values = LinkedHashMap<DocumentId, DocumentInitialMetadata>(16, 0.75f, true)

  init { require(maximumEntries > 0) }

  fun put(documentId: DocumentId, metadata: DocumentInitialMetadata) = synchronized(lock) {
    values[documentId] = metadata
    while (values.size > maximumEntries) {
      val eldest = values.entries.iterator()
      if (eldest.hasNext()) {
        eldest.next()
        eldest.remove()
      } else break
    }
  }

  fun get(documentId: DocumentId): DocumentInitialMetadata? = synchronized(lock) {
    values[documentId]
  }

  fun update(documentId: DocumentId, transform: (DocumentInitialMetadata) -> DocumentInitialMetadata): Boolean =
    synchronized(lock) {
      val current = values[documentId] ?: return@synchronized false
      values[documentId] = transform(current)
      true
    }

  fun remove(documentId: DocumentId): DocumentInitialMetadata? = synchronized(lock) {
    values.remove(documentId)
  }

  fun clear() = synchronized(lock) { values.clear() }
  fun size(): Int = synchronized(lock) { values.size }
}