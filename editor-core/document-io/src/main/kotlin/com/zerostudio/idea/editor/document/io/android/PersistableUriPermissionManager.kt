package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri

class PersistableUriPermissionManager(private val resolver: ContentResolver) {
  fun take(uri: Uri, resultFlags: Int): Boolean {
    if (resultFlags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION == 0) return false
    val modes = resultFlags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
    if (modes == 0) return false
    return try {
      resolver.takePersistableUriPermission(uri, modes)
      true
    } catch (_: SecurityException) {
      false
    } catch (_: IllegalArgumentException) {
      false
    }
  }

  fun release(uri: Uri, read: Boolean = true, write: Boolean = true): Boolean {
    var flags = 0
    if (read) flags = flags or Intent.FLAG_GRANT_READ_URI_PERMISSION
    if (write) flags = flags or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
    if (flags == 0) return false
    return try {
      resolver.releasePersistableUriPermission(uri, flags)
      true
    } catch (_: SecurityException) {
      false
    } catch (_: IllegalArgumentException) {
      false
    }
  }
}