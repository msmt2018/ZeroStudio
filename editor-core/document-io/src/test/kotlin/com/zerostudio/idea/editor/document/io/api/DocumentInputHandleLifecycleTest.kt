package com.zerostudio.idea.editor.document.io.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.URI

class DocumentInputHandleLifecycleTest {
  @Test fun closeIsIdempotentAndClosesOwnedStream() {
    var callbacks = 0
    val handle = DocumentInputHandle(
      ByteArrayInputStream(byteArrayOf(1, 2, 3)),
      DocumentResourceMetadata(URI("memory:test")),
    ) { callbacks++ }
    handle.close()
    handle.close()
    assertTrue(handle.isClosed)
    assertEquals(1, callbacks)
  }
}