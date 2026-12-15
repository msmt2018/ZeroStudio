package com.zerostudio.idea.editorcore.clipboard

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import com.zerostudio.idea.editorcore.actions.EditorClipboardPort
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Application-scoped Android implementation of the editor runtime clipboard port.
 *
 * The adapter retains only the application Context and ClipboardManager, never an Activity or
 * editor widget. All platform reads/writes are dispatched to [clipboardDispatcher]. Only explicit
 * text/plain clip items are consumed; URI, Intent and HTML-only payloads are not coerced into text.
 * The runtime gateway applies the authoritative UTF-8 byte budget before document insertion.
 */
class AndroidEditorClipboardPort(
  context: Context,
  private val clipboardDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  private val clipLabel: String = DEFAULT_CLIP_LABEL,
) : EditorClipboardPort {
  private val applicationContext = context.applicationContext
  private val clipboardManager = checkNotNull(
    applicationContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager,
  ) {
    "Android ClipboardManager is unavailable"
  }

  init {
    require(clipLabel.isNotBlank()) { "Clipboard label must not be blank" }
  }

  override suspend fun readPlainText(maxBytes: Int): String? = withContext(clipboardDispatcher) {
    require(maxBytes in 1..MAX_READ_BYTES) {
      "Clipboard read budget must be between 1 and $MAX_READ_BYTES bytes"
    }
    val clip = clipboardManager.primaryClip ?: return@withContext null
    if (!clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
      return@withContext null
    }

    val output = StringBuilder()
    var consumedBytes = 0L
    var itemCount = 0
    for (index in 0 until clip.itemCount) {
      val text = clip.getItemAt(index).text?.toString()?.takeIf(String::isNotEmpty) ?: continue
      val textBytes = utf8ByteLength(text) ?: return@withContext null
      val separatorBytes = if (itemCount == 0) 0L else 1L
      if (textBytes + separatorBytes > maxBytes.toLong() - consumedBytes) {
        return@withContext null
      }
      if (separatorBytes != 0L) output.append('\n')
      output.append(text)
      consumedBytes += textBytes + separatorBytes
      itemCount++
    }
    output.toString().takeIf { itemCount > 0 }
  }

  override suspend fun writePlainText(text: String) {
    withContext(clipboardDispatcher) {
      clipboardManager.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
    }
  }

  private fun utf8ByteLength(text: String): Long? {
    var bytes = 0L
    var index = 0
    while (index < text.length) {
      val char = text[index]
      val width = when {
        char.code <= 0x7f -> 1
        char.code <= 0x7ff -> 2
        Character.isHighSurrogate(char) -> {
          if (index + 1 >= text.length || !Character.isLowSurrogate(text[index + 1])) return null
          index++
          4
        }
        Character.isLowSurrogate(char) -> return null
        else -> 3
      }
      bytes = Math.addExact(bytes, width.toLong())
      index++
    }
    return bytes
  }

  companion object {
    const val DEFAULT_CLIP_LABEL = "ZeroStudio"
    const val MAX_READ_BYTES = 512 * 1024
  }
}
