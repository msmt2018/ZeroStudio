package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import com.zerostudio.idea.editor.document.io.metadata.LineEndingMap
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.nio.file.Files

class RecoveryCheckpointStoreTest {
  @Test fun streamsAndVerifiesCheckpointWithMetadata() = runBlocking {
    val directory = Files.createTempDirectory("recovery-checkpoint")
    try {
      val metadata = DocumentInitialMetadata(
        resource = DocumentResourceMetadata(URI("memory:doc"), providerRevision = "rev1"),
        encoding = DocumentEncodingState(),
        detectedBom = TextBom.NONE,
      )
      val store = FileRecoveryCheckpointStore(directory, readBufferBytes = 2)
      val checkpoint = store.write(FakeSnapshot("hello\nworld"), metadata, 4)
      assertTrue(store.verify(checkpoint))
      val restored = store.readMetadata(checkpoint.contentPath)
      assertEquals("memory:doc", restored?.sourceUri)
      assertEquals(4L, restored?.journalSequence)
      assertEquals("hello\nworld", store.openContent(checkpoint).use { it.readBytes().toString(Charsets.UTF_8) })
      store.delete(checkpoint)
      assertEquals(false, Files.exists(java.nio.file.Path.of(checkpoint.contentPath)))
    } finally {
      directory.toFile().deleteRecursively()
    }
  }

  private class FakeSnapshot(private val text: String) : DocumentSnapshot {
    private val bytes = text.toByteArray(Charsets.UTF_8)
    override val documentId = DocumentId("doc")
    override val version = DocumentVersion(3)
    override val byteLength = bytes.size.toLong()
    override val lineCount = 2L
    override val metadata = DocumentMetadata()
    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      val end = minOf(bytes.size, range.start.byteOffset.toInt() + maxBytes)
      val data = bytes.copyOfRange(range.start.byteOffset.toInt(), end)
      return TextChunk(TextRange(range.start, TextOffset(end.toLong())), data.toString(Charsets.UTF_8), end == bytes.size)
    }
    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)
    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding) = TextCoordinate(0, 0, encoding)
    override fun close() = Unit
  }
}