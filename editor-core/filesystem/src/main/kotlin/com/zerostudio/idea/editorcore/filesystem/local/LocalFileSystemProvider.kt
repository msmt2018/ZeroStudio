package com.zerostudio.idea.editorcore.filesystem.local

import android.net.Uri
import com.zerostudio.idea.editorcore.filesystem.FileMetadata
import com.zerostudio.idea.editorcore.filesystem.FileResource
import com.zerostudio.idea.editorcore.filesystem.FileSystemException
import com.zerostudio.idea.editorcore.filesystem.FileSystemProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Local file provider for app-accessible filesystem paths. */
class LocalFileSystemProvider : FileSystemProvider {
  override val scheme: String = "file"

  override suspend fun stat(resource: FileResource): FileMetadata? = withContext(Dispatchers.IO) {
    val file = resolve(resource)
    if (!file.exists()) return@withContext null
    FileMetadata(
      name = file.name,
      isDirectory = file.isDirectory,
      isFile = file.isFile,
      sizeBytes = if (file.isFile) file.length() else null,
      lastModifiedMillis = file.lastModified().takeIf { it > 0L },
      mimeType = null,
      canRead = file.canRead(),
      canWrite = file.canWrite(),
    )
  }

  override suspend fun list(directory: FileResource): List<FileResource> = withContext(Dispatchers.IO) {
    val file = resolve(directory)
    if (!file.isDirectory) throw FileSystemException("Not a directory: $directory")
    file.listFiles()?.map { FileResource(Uri.fromFile(it)) }
      ?: throw FileSystemException("Unable to list directory: $directory")
  }

  override suspend fun openRead(resource: FileResource): InputStream = withContext(Dispatchers.IO) {
    val file = resolve(resource)
    if (!file.isFile) throw FileSystemException("Not a regular file: $resource")
    FileInputStream(file)
  }

  override suspend fun openWrite(resource: FileResource, truncate: Boolean): OutputStream =
    withContext(Dispatchers.IO) {
      val file = resolve(resource)
      file.parentFile?.let { parent ->
        if (!parent.exists() && !parent.mkdirs()) {
          throw FileSystemException("Unable to create parent directory: $parent")
        }
      }
      FileOutputStream(file, !truncate)
    }

  override suspend fun createDirectory(directory: FileResource): FileResource =
    withContext(Dispatchers.IO) {
      val file = resolve(directory)
      if (!file.isDirectory && !file.mkdirs()) {
        throw FileSystemException("Unable to create directory: $directory")
      }
      FileResource(Uri.fromFile(file))
    }

  override suspend fun delete(resource: FileResource): Boolean = withContext(Dispatchers.IO) {
    resolve(resource).delete()
  }

  override suspend fun move(source: FileResource, target: FileResource): FileResource =
    withContext(Dispatchers.IO) {
      val sourceFile = resolve(source)
      val targetFile = resolve(target)
      require(sourceFile.exists()) { "Source does not exist: $source" }
      targetFile.parentFile?.let { parent ->
        if (!parent.exists() && !parent.mkdirs()) {
          throw FileSystemException("Unable to create target directory: $parent")
        }
      }
      if (!sourceFile.renameTo(targetFile)) {
        throw FileSystemException("Unable to move '$source' to '$target'")
      }
      FileResource(Uri.fromFile(targetFile))
    }

  private fun resolve(resource: FileResource): File {
    require(resource.scheme == scheme) { "Expected file URI, got: $resource" }
    val path = resource.uri.path ?: throw FileSystemException("File URI has no path: $resource")
    return File(path).canonicalFile
  }
}
