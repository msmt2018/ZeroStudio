package com.zerostudio.idea.editor.document.io.android

import android.content.ContentResolver
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.util.concurrent.atomic.AtomicBoolean

class AndroidDocumentObserver(
  private val resolver: ContentResolver,
  private val uri: Uri,
  private val onChanged: (selfChange: Boolean) -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)
  private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
    override fun onChange(selfChange: Boolean) {
      if (!closed.get()) onChanged(selfChange)
    }
  }

  fun start() {
    check(!closed.get()) { "Observer is closed" }
    resolver.registerContentObserver(uri, true, observer)
  }

  override fun close() {
    if (closed.compareAndSet(false, true)) resolver.unregisterContentObserver(observer)
  }
}