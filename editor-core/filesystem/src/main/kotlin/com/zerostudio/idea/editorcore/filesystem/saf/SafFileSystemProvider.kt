package com.zerostudio.idea.editorcore.filesystem.saf

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import com.zerostudio.idea.editorcore.filesystem.FileMetadata
import com.zerostudio.idea.editorcore.filesystem.FileResource
import com.zerostudio.idea.editorcore.filesystem.FileSystemException
import com.zerostudio.idea.editorcore.filesystem.FileSystemProvider
import com.zerostudio.idea.editorcore.filesystem.UnsupportedFileSystemOperationException
import java.io.InputStream
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** SAF provider. Document URIs remain opaque content:// URIs. */
class SafFileSystemProvider(
  private val contentResolver: ContentResolver,
) : FileSystemProvider {
  override val scheme: String = "content"

  override suspend fun stat(resource: FileResource): FileMetadata? = withContext(Dispatchers.IO) {
    requireContentUri(resource)
    query(resource.uri) { cursor ->
      if (!cursor.moveToFirst()) return@query null
      val flags = cursor.long(DocumentsContract.Document.COLUMN_FLAGS) ?: 0L
      val mime = cursor.string(DocumentsContract.Document.COLUMN_MIME_TYPE)
      val directory = mime == DocumentsContract.Document.MIME_TYPE_DIR
      FileMetadata(
        name = cursor.string(DocumentsContract.Document.COLUMN_DISPLAY_NAME).orEmpty(),
        isDirectory = directory,
        isFile = !directory,
        sizeBytes = cursor.long(DocumentsContract.Document.COLUMN_SIZE),
        lastModifiedMillis = cursor.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
        mimeType = mime,
        canRead = true,
        canWrite = flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE.toLong() != 0L,
      )
    }
  }

  override suspend fun list(directory: FileResource): List<FileResource> = withContext(Dispatchers.IO) {
    requireContentUri(directory)
    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
      directory.uri,
      DocumentsContract.getDocumentId(directory.uri),
    )
    val children = mutableListOf<FileResource>()
    query(childrenUri) { cursor ->
      while (cursor.moveToNext()) {
        val documentId = cursor.string(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
          ?: throw FileSystemException("SAF provider returned a child without a document ID")
        children += FileResource(
          DocumentsContract.buildDocumentUriUsingTree(directory.uri, documentId)
        )
      }
      children
    } ?: emptyList()
  }

  override suspend fun openRead(resource: FileResource): InputStream = withContext(Dispatchers.IO) {
    requireContentUri(resource)
    contentResolver.openInputStream(resource.uri)
      ?: throw FileSystemException("Unable to open SAF resource for reading: $resource")
  }

  override suspend fun openWrite(resource: FileResource, truncate: Boolean): OutputStream =
    withContext(Dispatchers.IO) {
      requireContentUri(resource)
      val mode = if (truncate) "wt" else "wa"
      contentResolver.openOutputStream(resource.uri, mode)
        ?: throw FileSystemException("Unable to open SAF resource for writing: $resource")
    }

  override suspend fun createFile(
    parent: FileResource,
    name: String,
    mimeType: String?,
  ): FileResource = withContext(Dispatchers.IO) {
    requireContentUri(parent)
    requireValidName(name)
    val created = DocumentsContract.createDocument(
      contentResolver,
      parent.uri,
      mimeType ?: "application/octet-stream",
      name,
    ) ?: throw FileSystemException("Unable to create SAF file '$name' under: $parent")
    FileResource(created)
  }

  override suspend fun createDirectory(parent: FileResource, name: String): FileResource =
    withContext(Dispatchers.IO) {
      requireContentUri(parent)
      requireValidName(name)
      val created = DocumentsContract.createDocument(
        contentResolver,
        parent.uri,
        DocumentsContract.Document.MIME_TYPE_DIR,
        name,
      ) ?: throw FileSystemException("Unable to create SAF directory '$name' under: $parent")
      FileResource(created)
    }

  override suspend fun delete(resource: FileResource): Boolean = withContext(Dispatchers.IO) {
    requireContentUri(resource)
    DocumentsContract.deleteDocument(contentResolver, resource.uri)
  }

  override suspend fun move(
    source: FileResource,
    targetParent: FileResource,
    newName: String?,
  ): FileResource {
    requireContentUri(source)
    requireContentUri(targetParent)
    throw UnsupportedFileSystemOperationException(
      "SAF move requires provider-specific parent-document identity and is not supported by this provider"
    )
  }

  private fun requireContentUri(resource: FileResource) {
    require(resource.scheme == scheme) { "Expected content URI, got: $resource" }
  }

  private fun requireValidName(name: String) {
    require(name.isNotBlank() && name != "." && name != ".." && '/' !in name && '\\' !in name) {
      "Invalid resource name: $name"
    }
  }

  private fun <T> query(uri: Uri, block: (Cursor) -> T): T? {
    val projection = arrayOf(
      DocumentsContract.Document.COLUMN_DOCUMENT_ID,
      DocumentsContract.Document.COLUMN_DISPLAY_NAME,
      DocumentsContract.Document.COLUMN_MIME_TYPE,
      DocumentsContract.Document.COLUMN_SIZE,
      DocumentsContract.Document.COLUMN_LAST_MODIFIED,
      DocumentsContract.Document.COLUMN_FLAGS,
    )
    return contentResolver.query(uri, projection, null, null, null)?.use(block)
  }

  private fun Cursor.string(column: String): String? {
    val index = getColumnIndex(column)
    return if (index >= 0 && !isNull(index)) getString(index) else null
  }

  private fun Cursor.long(column: String): Long? {
    val index = getColumnIndex(column)
    return if (index >= 0 && !isNull(index)) getLong(index) else null
  }
}
