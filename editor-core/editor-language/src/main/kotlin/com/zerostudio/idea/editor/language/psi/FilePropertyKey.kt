package com.zerostudio.idea.editor.language.psi

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.charset.StandardCharsets

/**
 * Typed persistent property associated with a stable VFS identity. The store is project-owned,
 * schema-versioned and URI-provider agnostic, so SAF-backed files need no java.io.File conversion.
 */
class FilePropertyKey<T : Any>(
  val propertyId: String,
  private val schemaVersion: Int,
  private val codec: Codec<T>,
) {
  interface Codec<T> {
    fun encode(value: T): ByteArray
    fun decode(bytes: ByteArray): T
  }

  init {
    require(propertyId.isNotBlank())
    require(schemaVersion > 0)
  }

  fun getPersistentValue(file: PsiVirtualFile?, project: PsiProject): T? {
    val stableId = stableId(file) ?: return null
    val bytes = project.filePropertyStore.read(stableId, propertyId, schemaVersion) ?: return null
    return try { codec.decode(bytes) } catch (_: Exception) { null }
  }

  fun setPersistentValue(file: PsiVirtualFile?, value: T, project: PsiProject): Boolean {
    val stableId = stableId(file) ?: return false
    val encoded = codec.encode(value)
    val previous = project.filePropertyStore.read(stableId, propertyId, schemaVersion)
    if (previous != null && previous.contentEquals(encoded)) return false
    return project.filePropertyStore.write(stableId, propertyId, schemaVersion, encoded)
  }

  fun removePersistentValue(file: PsiVirtualFile?, project: PsiProject) {
    stableId(file)?.let { project.filePropertyStore.remove(it, propertyId) }
  }

  private fun stableId(file: PsiVirtualFile?): String? =
    file?.takeIf { it.isValid }?.stableId?.takeIf { it.isNotBlank() }

  companion object {
    @JvmStatic fun stringKey(propertyId: String, schemaVersion: Int = 1): FilePropertyKey<String> =
      FilePropertyKey(propertyId, schemaVersion, object : Codec<String> {
        override fun encode(value: String): ByteArray = value.toByteArray(StandardCharsets.UTF_8)
        override fun decode(bytes: ByteArray): String = String(bytes, StandardCharsets.UTF_8)
      })

    @JvmStatic fun longKey(propertyId: String, schemaVersion: Int = 1): FilePropertyKey<Long> =
      FilePropertyKey(propertyId, schemaVersion, object : Codec<Long> {
        override fun encode(value: Long): ByteArray = ByteArrayOutputStream(8).use {
          DataOutputStream(it).writeLong(value); it.toByteArray()
        }
        override fun decode(bytes: ByteArray): Long {
          require(bytes.size == 8) { "Invalid Long property payload" }
          return DataInputStream(ByteArrayInputStream(bytes)).use { it.readLong() }
        }
      })
  }
}
