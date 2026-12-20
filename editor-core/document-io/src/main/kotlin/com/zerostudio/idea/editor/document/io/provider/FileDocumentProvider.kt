package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.api.*
import com.zerostudio.idea.editor.document.io.internal.DocumentIoRuntime
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.util.UUID

class FileDocumentProvider(
  override val id: String = "file",
  private val runtime: DocumentIoRuntime = DocumentIoRuntime(),
) : DocumentProvider {
  override fun supports(source: DocumentSource): Boolean = source.uri.scheme.equals("file", true)

  override fun capabilities(source: DocumentSource) = DocumentProviderCapabilities(
    read = CapabilitySupport.SUPPORTED, write = CapabilitySupport.SUPPORTED,
    seek = CapabilitySupport.SUPPORTED, metadata = CapabilitySupport.SUPPORTED,
    atomicReplace = CapabilitySupport.SUPPORTED, persistablePermission = CapabilitySupport.UNSUPPORTED,
    observeChanges = CapabilitySupport.UNKNOWN, durableSync = CapabilitySupport.SUPPORTED,
  )

  override suspend fun metadata(source: DocumentSource): DocumentResourceMetadata = withContext(runtime.dispatchers.read) {
    val target = path(source.uri)
    if (!Files.exists(target)) throw java.io.FileNotFoundException(target.toString())
    metadata(target, source)
  }

  override suspend fun openInput(source: DocumentSource): DocumentInputHandle = withContext(runtime.dispatchers.read) {
    val target = path(source.uri)
    if (!Files.isRegularFile(target) || !Files.isReadable(target)) {
      throw DocumentIoFailure.PermissionDenied("Resource is not a readable regular file: $target")
    }
    val resource = metadata(target, source)
    DocumentInputHandle(FileInputStream(target.toFile()), resource)
  }

  override suspend fun openOutput(source: DocumentSource, requireAtomicReplace: Boolean): DocumentOutputHandle =
    withContext(runtime.dispatchers.write) {
      val destination = path(source.uri)
      val parent = destination.parent ?: throw IllegalArgumentException("Destination has no parent: $destination")
      Files.createDirectories(parent)
      if (Files.exists(destination) && !Files.isWritable(destination)) {
        throw DocumentIoFailure.ReadOnlyResource(destination.toString())
      }
      val original = if (Files.exists(destination)) metadata(destination, source) else null
      val temporary = parent.resolve(".${destination.fileName}.zerostudio-${UUID.randomUUID()}.tmp")
      val stream = FileOutputStream(temporary.toFile())
      val expectedRevision = original?.providerRevision
      ManagedDocumentOutputHandle(
        metadata = original ?: DocumentResourceMetadata(source.uri, source.displayName, source.mimeType),
        output = stream,
        prepareAction = { stream.fd.sync() },
        commitAction = {
          withContext(runtime.dispatchers.write) {
            val latest = if (Files.exists(destination)) metadata(destination, source).providerRevision else null
            if (latest != expectedRevision) {
              Files.deleteIfExists(temporary)
              throw DocumentIoFailure.RevisionConflict("File changed while save was in progress: $destination")
            }
            try {
              if (requireAtomicReplace) {
                Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING)
              } else {
                try { Files.move(temporary, destination, ATOMIC_MOVE, REPLACE_EXISTING) }
                catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                  Files.move(temporary, destination, REPLACE_EXISTING)
                }
              }
            } catch (failure: Throwable) {
              Files.deleteIfExists(temporary)
              throw failure
            }
            metadata(destination, source)
          }
        },
        abortAction = { withContext(runtime.dispatchers.write) { Files.deleteIfExists(temporary) } },
        closeAction = { runCatching { Files.deleteIfExists(temporary) } },
      )
    }

  private fun path(uri: java.net.URI): Path {
    require(uri.scheme.equals("file", true)) { "Not a file URI: $uri" }
    return java.nio.file.Paths.get(uri).toAbsolutePath().normalize()
  }

  private fun metadata(path: Path, source: DocumentSource): DocumentResourceMetadata {
    val attributes = Files.readAttributes(path, java.nio.file.attribute.BasicFileAttributes::class.java)
    val size = attributes.size()
    val modified = attributes.lastModifiedTime().toMillis()
    val revision = "${attributes.fileKey() ?: path.toAbsolutePath().normalize()}:$size:${attributes.lastModifiedTime()}"
    return DocumentResourceMetadata(
      uri = source.uri,
      displayName = source.displayName ?: path.fileName?.toString(),
      mimeType = source.mimeType ?: Files.probeContentType(path),
      byteLength = size,
      modifiedAtMillis = modified,
      providerRevision = revision,
      isReadOnly = !Files.isWritable(path),
    )
  }
}