package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class InMemoryDocumentProvider(
  override val id: String = "memory",
) : DocumentProvider {
  private data class Entry(
    var bytes: ByteArray,
    var revision: Long,
    var modifiedAt: Long,
    var readOnly: Boolean,
  )
  private val entries = ConcurrentHashMap<URI, Entry>()
  private val mutexes = ConcurrentHashMap<URI, Mutex>()
  private val revisions = AtomicLong()

  override fun supports(source: DocumentSource): Boolean = source.uri.scheme.equals("memory", true)

  override fun capabilities(source: DocumentSource) = DocumentProviderCapabilities(
    read = CapabilitySupport.SUPPORTED,
    write = CapabilitySupport.SUPPORTED,
    seek = CapabilitySupport.UNSUPPORTED,
    metadata = CapabilitySupport.SUPPORTED,
    atomicReplace = CapabilitySupport.SUPPORTED,
    observeChanges = CapabilitySupport.SUPPORTED,
    durableSync = CapabilitySupport.UNSUPPORTED,
  )

  fun put(uri: URI, bytes: ByteArray, readOnly: Boolean = false) {
    require(uri.scheme.equals("memory", true))
    entries[uri] = Entry(bytes.copyOf(), revisions.incrementAndGet(), System.currentTimeMillis(), readOnly)
  }

  fun bytes(uri: URI): ByteArray? = entries[uri]?.bytes?.copyOf()

  override suspend fun metadata(source: DocumentSource): DocumentResourceMetadata {
    val entry = entries[source.uri] ?: throw java.io.FileNotFoundException(source.uri.toString())
    return entry.toMetadata(source.uri, source.displayName, source.mimeType)
  }

  override suspend fun openInput(source: DocumentSource): DocumentInputHandle {
    val entry = entries[source.uri] ?: throw java.io.FileNotFoundException(source.uri.toString())
    return DocumentInputHandle(ByteArrayInputStream(entry.bytes.copyOf()), entry.toMetadata(source.uri, source.displayName, source.mimeType))
  }

  override suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle {
    if (requireAtomicReplace && capabilities(source).atomicReplace != CapabilitySupport.SUPPORTED) {
      throw DocumentIoFailure.AtomicReplaceUnavailable("Memory provider cannot atomically replace resource")
    }
    val current = entries[source.uri]
    if (current?.readOnly == true) throw DocumentIoFailure.ReadOnlyResource(source.uri.toString())
    val expectedRevision = current?.revision
    val buffer = ByteArrayOutputStream()
    val metadata = current?.toMetadata(source.uri, source.displayName, source.mimeType)
      ?: DocumentResourceMetadata(source.uri, source.displayName, source.mimeType)
    return ManagedDocumentOutputHandle(
      metadata = metadata,
      output = buffer,
      prepareAction = { },
      commitAction = {
        mutexes.computeIfAbsent(source.uri) { Mutex() }.withLock {
          val latest = entries[source.uri]
          if (latest?.revision != expectedRevision) {
            throw DocumentIoFailure.RevisionConflict("Memory resource changed during write")
          }
          val bytes = buffer.toByteArray()
          val revision = revisions.incrementAndGet()
          val updated = Entry(bytes, revision, System.currentTimeMillis(), false)
          entries[source.uri] = updated
          updated.toMetadata(source.uri, source.displayName, source.mimeType)
        }
      },
      abortAction = { },
    )
  }

  private fun Entry.toMetadata(uri: URI, name: String?, mime: String?) = DocumentResourceMetadata(
    uri = uri,
    displayName = name,
    mimeType = mime,
    byteLength = bytes.size.toLong(),
    modifiedAtMillis = modifiedAt,
    providerRevision = DocumentProviderRevision(revision.toString()).value,
    isReadOnly = readOnly,
  )
}