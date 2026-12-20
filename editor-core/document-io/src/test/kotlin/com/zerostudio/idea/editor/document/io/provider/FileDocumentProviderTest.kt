package com.zerostudio.idea.editor.document.io.provider

import com.zerostudio.idea.editor.api.document.DocumentSource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.nio.file.Files

class FileDocumentProviderTest {
  @Test fun writesThroughSiblingTemporaryFile() = runBlocking {
    val directory = Files.createTempDirectory("document-io-test")
    try {
      val file = directory.resolve("sample.txt")
      Files.write(file, byteArrayOf(1, 2))
      val source = DocumentSource(file.toUri())
      val provider = FileDocumentProvider()
      val output = provider.openOutput(source, requireAtomicReplace = true)
      output.outputStream().write(byteArrayOf(7, 8, 9))
      output.prepare()
      output.commit()
      assertArrayEquals(byteArrayOf(7, 8, 9), Files.readAllBytes(file))
    } finally {
      directory.toFile().deleteRecursively()
    }
  }
}