package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.api.DocumentResourceMetadata
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.nio.file.Files

class RecoveryLargeDocumentTest {
  @Test fun checkpointsOneHundredMiBThroughBoundedSnapshotWindows() = runBlocking {
    val directory = Files.createTempDirectory("recovery-100mib")
    val snapshot = GeneratedSnapshot(100L * 1024L * 1024L)
    try {
      val metadata = DocumentInitialMetadata(
        DocumentResourceMetadata(URI("memory:large-recovery"), byteLength = snapshot.byteLength),
        DocumentEncodingState(),
        TextBom.NONE,
      )
      val store = FileRecoveryCheckpointStore(directory, readBufferBytes = 256 * 1024)
      val checkpoint = store.write(snapshot, metadata, 1)
      assertEquals(snapshot.byteLength, checkpoint.contentBytes)
      assertTrue(store.verify(checkpoint))
      store.delete(checkpoint)
    } finally {
      snapshot.close()
      directory.toFile().deleteRecursively()
    }
  }

  private class GeneratedSnapshot(override val byteLength: Long) : DocumentSnapshot {
    override val documentId = DocumentId("large-recovery")
    override val version = DocumentVersion(4)
    override val lineCount = 1L
    override val metadata = DocumentMetadata()
    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      val count = minOf(maxBytes.toLong(), range.end.byteOffset - range.start.byteOffset).toInt()
      val text = "a".repeat(count)
      val end = range.start.byteOffset + count
      return TextChunk(TextRange(range.start, TextOffset(end)), text, end == byteLength)
    }
    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)
    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding) = TextCoordinate(0, 0, encoding)
    override fun close() = Unit
  }
}