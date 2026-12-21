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

  suspend fun createFile(
    parent: FileResource,
    name: String,
    mimeType: String? = null,
  ): FileResource = registry.providerFor(parent).createFile(parent, name, mimeType)

  suspend fun createDirectory(parent: FileResource, name: String): FileResource =
    registry.providerFor(parent).createDirectory(parent, name)

  suspend fun delete(resource: FileResource): Boolean =
    registry.providerFor(resource).delete(resource)

  suspend fun move(
    source: FileResource,
    targetParent: FileResource,
    newName: String? = null,
  ): FileResource {
    val sourceProvider = registry.providerFor(source)
    val targetProvider = registry.providerFor(targetParent)
    if (sourceProvider !== targetProvider) {
      throw UnsupportedFileSystemOperationException(
        "Moving resources between filesystem providers is not supported"
      )
    }
    return sourceProvider.move(source, targetParent, newName)
  }
}
