package com.zerostudio.idea.editor.language.psi

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * Android SQLite-backed implementation of persistent PSI file properties.
 *
 * The database is injected and remains owned by the project storage layer. File identity is the
 * VFS stable ID, never a filesystem path, so SAF and non-file URI providers are supported.
 */
class AndroidSqlitePsiFilePropertyStore(
  private val database: SQLiteDatabase,
) : PsiFilePropertyStore {
  private val lock = Any()

  init {
    check(database.isOpen) { "Project property database is closed" }
    database.execSQL(
      """
      CREATE TABLE IF NOT EXISTS psi_file_properties (
        file_id TEXT NOT NULL,
        property_id TEXT NOT NULL,
        schema_version INTEGER NOT NULL,
        value BLOB NOT NULL,
        PRIMARY KEY (file_id, property_id, schema_version)
      )
      """.trimIndent(),
    )
  }

  override fun read(fileStableId: String, propertyId: String, schemaVersion: Int): ByteArray? {
    validateKey(fileStableId, propertyId, schemaVersion)
    synchronized(lock) {
      database.rawQuery(
        "SELECT value FROM psi_file_properties WHERE file_id = ? AND property_id = ? AND schema_version = ?",
        arrayOf(fileStableId, propertyId, schemaVersion.toString()),
      ).use { cursor ->
        if (!cursor.moveToFirst()) return null
        return cursor.getBlob(0)?.copyOf()
      }
    }
  }

  override fun write(
    fileStableId: String,
    propertyId: String,
    schemaVersion: Int,
    value: ByteArray,
  ): Boolean {
    validateKey(fileStableId, propertyId, schemaVersion)
    val stableCopy = value.copyOf()
    synchronized(lock) {
      database.beginTransaction()
      try {
        val existing = database.rawQuery(
          "SELECT value FROM psi_file_properties WHERE file_id = ? AND property_id = ? AND schema_version = ?",
          arrayOf(fileStableId, propertyId, schemaVersion.toString()),
        ).use { cursor -> if (cursor.moveToFirst()) cursor.getBlob(0) else null }
        if (existing != null && existing.contentEquals(stableCopy)) {
          database.setTransactionSuccessful()
          return false
        }
        val values = ContentValues(4).apply {
          put("file_id", fileStableId)
          put("property_id", propertyId)
          put("schema_version", schemaVersion)
          put("value", stableCopy)
        }
        val row = database.insertWithOnConflict(
          "psi_file_properties", null, values, SQLiteDatabase.CONFLICT_REPLACE,
        )
        check(row != -1L) { "SQLite failed to persist PSI file property" }
        database.setTransactionSuccessful()
        return true
      } finally {
        database.endTransaction()
      }
    }
  }

  override fun remove(fileStableId: String, propertyId: String) {
    require(fileStableId.isNotBlank() && propertyId.isNotBlank())
    synchronized(lock) {
      database.delete(
        "psi_file_properties",
        "file_id = ? AND property_id = ?",
        arrayOf(fileStableId, propertyId),
      )
    }
  }

  private fun validateKey(fileStableId: String, propertyId: String, schemaVersion: Int) {
    require(fileStableId.isNotBlank())
    require(propertyId.isNotBlank())
    require(schemaVersion > 0)
    check(database.isOpen) { "Project property database is closed" }
  }
}
