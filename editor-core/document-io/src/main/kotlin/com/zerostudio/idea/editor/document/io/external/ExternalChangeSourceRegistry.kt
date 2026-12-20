package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.model.DocumentId
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

fun interface ExternalChangeRegistration : AutoCloseable {
  override fun close()
}

fun interface ExternalChangeSource {
  fun observe(documentId: DocumentId, onChanged: () -> Unit): ExternalChangeRegistration
}

/** Owns one registration per document/source pair and closes replaced registrations. */
class ExternalChangeSourceRegistry {
  private data class Key(val documentId: DocumentId, val sourceId: String)
  private val registrations = ConcurrentHashMap<Key, ExternalChangeRegistration>()

  fun register(documentId: DocumentId, sourceId: String, source: ExternalChangeSource, onChanged: () -> Unit) {
    require(sourceId.isNotBlank())
    val next = source.observe(documentId, onChanged)
    registrations.put(Key(documentId, sourceId), next)?.let { runCatching { it.close() } }
  }

  fun unregister(documentId: DocumentId, sourceId: String): Boolean {
    val removed = registrations.remove(Key(documentId, sourceId)) ?: return false
    runCatching { removed.close() }
    return true
  }

  fun unregisterDocument(documentId: DocumentId) {
    registrations.keys.filter { it.documentId == documentId }.forEach { unregister(it.documentId, it.sourceId) }
  }

  fun close() {
    registrations.values.toList().forEach { runCatching { it.close() } }
    registrations.clear()
  }

  fun registrationCount(): Int = registrations.size
}