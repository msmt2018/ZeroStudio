package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import java.io.InputStream
import java.io.OutputStream
import java.net.URI

class AndroidContentResolverAccess(private val resolver: ContentResolver) {
  data class QueryMetadata(
    val displayName: String?,
    val byteLength: Long?,
    val modifiedAtMillis: Long?,
    val flags: Long?,
  )

  fun query(uri: Uri): QueryMetadata {
    val projection = arrayOf(
      OpenableColumns.DISPLAY_NAME,
      OpenableColumns.SIZE,
      DocumentsContract.Document.COLUMN_LAST_MODIFIED,
      DocumentsContract.Document.COLUMN_FLAGS,
    )
    val cursor = runCatching { resolver.query(uri, projection, null, null, null) }.getOrNull()
    return cursor.use { value ->
      if (value == null || !value.moveToFirst()) return@use QueryMetadata(null, null, null, null)
      QueryMetadata(
        displayName = value.string(OpenableColumns.DISPLAY_NAME),
        byteLength = value.long(OpenableColumns.SIZE),
        modifiedAtMillis = value.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
        flags = value.long(DocumentsContract.Document.COLUMN_FLAGS),
      )
    }
  }

  fun openInput(uri: Uri): InputStream =
    resolver.openInputStream(uri) ?: throw java.io.FileNotFoundException(uri.toString())

  fun openOutput(uri: Uri): OutputStream =
    resolver.openOutputStream(uri, "wt") ?: throw java.io.FileNotFoundException(uri.toString())

  fun mimeType(uri: Uri): String? = resolver.getType(uri)

  private fun Cursor.string(name: String): String? {
    val index = getColumnIndex(name)
    return if (index >= 0 && !isNull(index)) getString(index) else null
  }

  private fun Cursor.long(name: String): Long? {
    val index = getColumnIndex(name)
    return if (index >= 0 && !isNull(index)) getLong(index) else null
  }
}