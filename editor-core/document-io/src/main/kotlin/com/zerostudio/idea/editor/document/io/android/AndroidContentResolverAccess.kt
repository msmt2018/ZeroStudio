package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.InputStream
import java.io.OutputStream

class AndroidContentResolverAccess(private val resolver: ContentResolver) {
  data class QueryMetadata(
    val displayName: String?,
    val byteLength: Long?,
    val modifiedAtMillis: Long?,
    val flags: Long?,
  )

  fun query(uri: Uri): QueryMetadata {
    val documentProjection = arrayOf(
      OpenableColumns.DISPLAY_NAME,
      OpenableColumns.SIZE,
      DocumentsContract.Document.COLUMN_LAST_MODIFIED,
      DocumentsContract.Document.COLUMN_FLAGS,
    )
    val documentCursor = runCatching {
      resolver.query(uri, documentProjection, null, null, null)
    }.getOrNull()
    if (documentCursor != null) return documentCursor.use { cursor ->
      if (!cursor.moveToFirst()) QueryMetadata(null, null, null, null)
      else QueryMetadata(
        cursor.string(OpenableColumns.DISPLAY_NAME),
        cursor.long(OpenableColumns.SIZE),
        cursor.long(DocumentsContract.Document.COLUMN_LAST_MODIFIED),
        cursor.long(DocumentsContract.Document.COLUMN_FLAGS),
      )
    }

    val openableCursor = runCatching {
      resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
    }.getOrNull()
    return openableCursor.use { cursor ->
      if (cursor == null || !cursor.moveToFirst()) QueryMetadata(null, null, null, null)
      else QueryMetadata(
        cursor.string(OpenableColumns.DISPLAY_NAME),
        cursor.long(OpenableColumns.SIZE),
        null,
        null,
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