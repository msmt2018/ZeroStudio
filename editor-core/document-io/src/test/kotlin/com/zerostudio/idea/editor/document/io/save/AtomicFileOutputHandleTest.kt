package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSource
import com.zerostudio.idea.editor.document.io.provider.FileDocumentProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class AtomicFileOutputHandleTest {
  @Test fun commitsPreparedSiblingFile() = runBlocking {
    val directory = Files.createTempDirectory("atomic-output")
    try {
      val path = directory.resolve("target.txt")
      Files.writeString(path, "before")
      val handle = AtomicFileOutputHandle.open(FileDocumentProvider(), DocumentSource(path.toUri()))
      handle.outputStream().write("after".toByteArray())
      handle.prepare()
      handle.commit()
      assertEquals("after", Files.readString(path))
    } finally {
      directory.toFile().deleteRecursively()
    }
  }
}