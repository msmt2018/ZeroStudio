package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.net.URI

class InMemoryDocumentProviderTest {
  @Test fun readsAndAtomicallyReplacesBytes() = runBlocking {
    val provider = InMemoryDocumentProvider()
    val uri = URI("memory:sample")
    provider.put(uri, byteArrayOf(1, 2))
    val source = DocumentSource(uri)
    val input = provider.openInput(source)
    assertArrayEquals(byteArrayOf(1, 2), input.stream.readBytes())
    input.close()
    val output = provider.openOutput(source, requireAtomicReplace = true)
    output.outputStream().write(byteArrayOf(3, 4, 5))
    output.prepare()
    output.commit()
    assertArrayEquals(byteArrayOf(3, 4, 5), provider.bytes(uri))
  }
}