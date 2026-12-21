package com.zerostudio.idea.editorcore.filesystem

import java.io.InputStream
import java.io.OutputStream

/** Small facade that routes resource operations to the matching provider. */
class FileSystem(
  val registry: FileSystemRegistry,
) {
  suspend fun stat(resource: FileResource): FileMetadata? =
    registry.providerFor(resource).stat(resource)

  suspend fun list(directory: FileResource): List<FileResource> =
    registry.providerFor(directory).list(directory)

  suspend fun openRead(resource: FileResource): InputStream =
    registry.providerFor(resource).openRead(resource)

  suspend fun openWrite(resource: FileResource, truncate: Boolean = true): OutputStream =
    registry.providerFor(resource).openWrite(resource, truncate)

  suspend fun createDirectory(directory: FileResource): FileResource =
    registry.providerFor(directory).createDirectory(directory)

  suspend fun delete(resource: FileResource): Boolean =
    registry.providerFor(resource).delete(resource)

  suspend fun move(source: FileResource, target: FileResource): FileResource {
    val sourceProvider = registry.providerFor(source)
    val targetProvider = registry.providerFor(target)
    if (sourceProvider !== targetProvider) {
      throw UnsupportedFileSystemOperationException(
        "Moving resources between filesystem providers is not supported"
      )
    }
    return sourceProvider.move(source, target)
  }
}
