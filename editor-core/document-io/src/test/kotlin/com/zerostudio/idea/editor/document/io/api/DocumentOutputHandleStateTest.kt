package com.zerostudio.idea.editor.document.io.api

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URI

class DocumentOutputHandleStateTest {
  @Test fun transitionsThroughPrepareAndCommit() = runBlocking {
    val metadata = DocumentResourceMetadata(URI("memory:test"))
    val handle = ManagedDocumentOutputHandle(metadata, ByteArrayOutputStream(), {}, { metadata }, {})
    handle.outputStream().write(byteArrayOf(1))
    handle.prepare()
    assertEquals(DocumentOutputState.PREPARED, handle.state)
    handle.commit()
    assertEquals(DocumentOutputState.COMMITTED, handle.state)
    handle.abort()
    assertEquals(DocumentOutputState.COMMITTED, handle.state)
  }

  @Test fun abortIsTerminalAndIdempotent() = runBlocking {
    val metadata = DocumentResourceMetadata(URI("memory:test"))
    val handle = ManagedDocumentOutputHandle(metadata, ByteArrayOutputStream(), {}, { metadata }, {})
    handle.outputStream()
    handle.abort()
    handle.abort()
    assertEquals(DocumentOutputState.ABORTED, handle.state)
  }
}