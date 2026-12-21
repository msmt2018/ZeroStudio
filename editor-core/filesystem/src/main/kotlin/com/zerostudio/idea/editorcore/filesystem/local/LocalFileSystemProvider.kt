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

  override suspend fun createFile(
    parent: FileResource,
    name: String,
    mimeType: String?,
  ): FileResource = withContext(Dispatchers.IO) {
    requireValidName(name)
    val parentFile = resolve(parent)
    if (!parentFile.isDirectory) throw FileSystemException("Not a directory: $parent")
    val file = File(parentFile, name)
    if (!file.createNewFile()) throw FileSystemException("File already exists: $file")
    FileResource(Uri.fromFile(file.canonicalFile))
  }

  override suspend fun createDirectory(parent: FileResource, name: String): FileResource =
    withContext(Dispatchers.IO) {
      requireValidName(name)
      val parentFile = resolve(parent)
      if (!parentFile.isDirectory) throw FileSystemException("Not a directory: $parent")
      val directory = File(parentFile, name)
      if (!directory.mkdir()) throw FileSystemException("Unable to create directory: $directory")
      FileResource(Uri.fromFile(directory.canonicalFile))
    }

  override suspend fun delete(resource: FileResource): Boolean = withContext(Dispatchers.IO) {
    resolve(resource).delete()
  }

  override suspend fun move(
    source: FileResource,
    targetParent: FileResource,
    newName: String?,
  ): FileResource = withContext(Dispatchers.IO) {
    val sourceFile = resolve(source)
    val targetParentFile = resolve(targetParent)
    if (!sourceFile.exists()) throw FileSystemException("Source does not exist: $source")
    if (!targetParentFile.isDirectory) throw FileSystemException("Target parent is not a directory: $targetParent")
    val targetFile = File(targetParentFile, newName ?: sourceFile.name)
    if (targetFile.exists()) throw FileSystemException("Target already exists: $targetFile")
    if (!sourceFile.renameTo(targetFile)) {
      throw FileSystemException("Unable to move '$source' into '$targetParent'")
    }
    FileResource(Uri.fromFile(targetFile.canonicalFile))
  }

  private fun requireValidName(name: String) {
    require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
      "Invalid resource name: $name"
    }
  }

  private fun resolve(resource: FileResource): File {
    require(resource.scheme == scheme) { "Expected file URI, got: $resource" }
    val path = resource.uri.path ?: throw FileSystemException("File URI has no path: $resource")
    return File(path).canonicalFile
  }
}
