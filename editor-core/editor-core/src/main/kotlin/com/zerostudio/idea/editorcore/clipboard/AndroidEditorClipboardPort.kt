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

  override suspend fun readPlainText(): String? = withContext(clipboardDispatcher) {
    val clip = clipboardManager.primaryClip ?: return@withContext null
    if (!clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) {
      return@withContext null
    }

    val items = ArrayList<String>(clip.itemCount)
    for (index in 0 until clip.itemCount) {
      val text = clip.getItemAt(index).text?.toString()
      if (!text.isNullOrEmpty()) items += text
    }
    items.takeIf { it.isNotEmpty() }?.joinToString(separator = "\n")
  }

  override suspend fun writePlainText(text: String) {
    withContext(clipboardDispatcher) {
      clipboardManager.setPrimaryClip(ClipData.newPlainText(clipLabel, text))
    }
  }

  companion object {
    const val DEFAULT_CLIP_LABEL = "ZeroStudio"
  }
}
