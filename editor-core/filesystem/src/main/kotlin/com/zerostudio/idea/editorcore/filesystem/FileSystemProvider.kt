package com.zerostudio.idea.editorcore.filesystem

import java.io.InputStream
import java.io.OutputStream

/**
 * Provider contract. Implementations must perform blocking platform I/O away
 * from the main thread. Streams are owned by the caller and must be closed.
 */
interface FileSystemProvider {
  val scheme: String

  suspend fun stat(resource: FileResource): FileMetadata?

  suspend fun list(directory: FileResource): List<FileResource>

  suspend fun openRead(resource: FileResource): InputStream

  suspend fun openWrite(resource: FileResource, truncate: Boolean = true): OutputStream

  suspend fun createFile(
    parent: FileResource,
    name: String,
    mimeType: String? = null,
  ): FileResource

  suspend fun createDirectory(parent: FileResource, name: String): FileResource

  suspend fun delete(resource: FileResource): Boolean

  suspend fun move(
    source: FileResource,
    targetParent: FileResource,
    newName: String? = null,
  ): FileResource
}

open class FileSystemException(
  message: String,
  cause: Throwable? = null,
) : Exception(message, cause)

class UnsupportedFileSystemOperationException(message: String) :
  FileSystemException(message)
