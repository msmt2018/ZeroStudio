package com.zerostudio.idea.editorcore.filesystem

import android.net.Uri

/**
 * Stable address of a resource owned by a filesystem provider.
 *
 * The URI is provider-native. In particular, content:// resources are never
 * converted to java.io.File.
 */
@JvmInline
value class FileResource(val uri: Uri) {
  val scheme: String
    get() = uri.scheme?.lowercase()
      ?: throw IllegalArgumentException("A filesystem resource URI must have a scheme")

  override fun toString(): String = uri.toString()

  companion object {
    fun parse(value: String): FileResource = FileResource(Uri.parse(value).also {
      require(!it.scheme.isNullOrBlank()) { "A filesystem resource URI must have a scheme: $value" }
    })
  }
}
