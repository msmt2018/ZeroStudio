package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.document.io.api.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URI

class AtomicSaveFailureTest {
  @Test fun failedPrepareAbortsTemporaryOutput() = runBlocking {
    val metadata = DocumentResourceMetadata(URI("memory:failure"))
    var aborted = false
    val handle = ManagedDocumentOutputHandle(
      metadata, ByteArrayOutputStream(),
      prepareAction = { throw java.io.IOException("sync failed") },
      commitAction = { metadata },
      abortAction = { aborted = true },
    )
    handle.outputStream().write(1)
    assertThrows(java.io.IOException::class.java) { runBlocking { handle.prepare() } }
    assertTrue(aborted)
    assertEquals(DocumentOutputState.ABORTED, handle.state)
  }
}