package com.zerostudio.idea.editorcore.clipboard

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.ClipboardManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidEditorClipboardPortTest {
  private val context: Context = ApplicationProvider.getApplicationContext()
  private val manager: ClipboardManager =
    context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
  private val port = AndroidEditorClipboardPort(context)

  @After
  fun clearClipboard() {
    manager.setPrimaryClip(ClipData.newPlainText("test-cleanup", ""))
  }

  @Test
  fun writeAndReadPlainTextUsesApplicationClipboard() = runBlocking {
    val text = "ZeroStudio clipboard\nUTF-8: 😀"
    port.writePlainText(text)

    assertEquals(text, port.readPlainText(512 * 1024))
    assertEquals(AndroidEditorClipboardPort.DEFAULT_CLIP_LABEL, manager.primaryClipDescription.label)
  }

  @Test
  fun joinsMultiplePlainTextClipItemsInOrder() = runBlocking {
    val clip = ClipData.newPlainText("multi", "first")
    clip.addItem(ClipData.Item("second"))
    clip.addItem(ClipData.Item("third"))
    manager.setPrimaryClip(clip)

    assertEquals("first\nsecond\nthird", port.readPlainText(512 * 1024))
  }

  @Test
  fun ignoresNonTextClipboardPayloads() = runBlocking {
    manager.setPrimaryClip(ClipData.newIntent("intent", Intent("com.zerostudio.TEST")))

    assertNull(port.readPlainText(512 * 1024))
  }
}
