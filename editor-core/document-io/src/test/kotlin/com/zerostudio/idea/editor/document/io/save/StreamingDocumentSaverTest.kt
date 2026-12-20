package com.zerostudio.idea.editor.document.io.save

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.api.*
import com.zerostudio.idea.editor.document.io.metadata.LineEndingKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets

class StreamingDocumentSaverTest {
  @Test fun serializesMixedLineEndingsWithoutFlatteningSnapshot() = runBlocking {
    val text = "a\nb\nc"
    val snapshot = FakeSnapshot(text)
    val outputBytes = ByteArrayOutputStream()
    val metadata = DocumentResourceMetadata(URI("memory:out"))
    val handle = ManagedDocumentOutputHandle(metadata, outputBytes, {}, { metadata }, {})
    val map = com.zerostudio.idea.editor.document.io.metadata.LineEndingMap(
      listOf(
        com.zerostudio.idea.editor.document.io.metadata.LineEndingMap.Run(LineEndingKind.CRLF, 1),
        com.zerostudio.idea.editor.document.io.metadata.LineEndingMap.Run(LineEndingKind.CR, 1),
      ),
    )
    StreamingDocumentSaver(readBufferBytes = 2).save(
      snapshot, handle,
      DocumentSerializationPlan(StandardCharsets.UTF_8, TextBom.NONE, map, LineEndingKind.LF),
    )
    assertArrayEquals("a\r\nb\rc".toByteArray(StandardCharsets.UTF_8), outputBytes.toByteArray())
  }

  private class FakeSnapshot(private val text: String) : DocumentSnapshot {
    override val documentId = DocumentId("test")
    override val version = DocumentVersion(7)
    override val byteLength = text.toByteArray(Charsets.UTF_8).size.toLong()
    override val lineCount = text.count { it == '\n' }.toLong() + 1
    override val metadata = DocumentMetadata()
    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      val bytes = text.toByteArray(Charsets.UTF_8)
      val end = minOf(bytes.size, range.start.byteOffset.toInt() + maxBytes)
      var safeEnd = end
      while (safeEnd > range.start.byteOffset.toInt() &&
        (bytes[safeEnd - 1].toInt() and 0xC0) == 0x80) safeEnd--
      val actual = bytes.copyOfRange(range.start.byteOffset.toInt(), safeEnd)
      return TextChunk(TextRange(TextOffset(range.start.byteOffset), TextOffset(safeEnd.toLong())), actual.toString(Charsets.UTF_8), safeEnd == bytes.size)
    }
    override suspend fun offsetAt(coordinate: TextCoordinate) = TextOffset(0)
    override suspend fun coordinateAt(offset: TextOffset, encoding: TextCoordinateEncoding) = TextCoordinate(0, 0, encoding)
    override fun close() = Unit
  }
}