package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.PositionEncodingKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

class LspPositionMapperTest {
  @Test
  fun roundTripsUtf16CoordinatesAndUtf8ByteOffsets() = runBlocking {
    val snapshot = StringSnapshot("a😀b\nc")
    val mapper = LspPositionMapper(snapshot)

    val emojiEnd = mapper.toEditorOffset(position(0, 3))
    assertEquals(5L, emojiEnd.byteOffset)
    assertEquals(position(0, 3), mapper.toLspPosition(emojiEnd))

    val secondLineStart = mapper.toEditorOffset(position(1, 0))
    assertEquals(7L, secondLineStart.byteOffset)
    assertEquals(position(1, 0), mapper.toLspPosition(secondLineStart))
  }

  @Test
  fun mapsUtf8NegotiatedCharacterUnits() = runBlocking {
    val snapshot = StringSnapshot("a😀b")
    val mapper = LspPositionMapper(snapshot, PositionEncodingKind.UTF8)

    assertEquals(5L, mapper.toEditorOffset(position(0, 5)).byteOffset)
    assertEquals(position(0, 5), mapper.toLspPosition(TextOffset(5)))
  }

  @Test
  fun mapsUtf32NegotiatedCharacterUnits() = runBlocking {
    val snapshot = StringSnapshot("a😀b")
    val mapper = LspPositionMapper(snapshot, PositionEncodingKind.UTF32)

    assertEquals(5L, mapper.toEditorOffset(position(0, 2)).byteOffset)
    assertEquals(position(0, 2), mapper.toLspPosition(TextOffset(5)))
  }

  @Test
  fun rejectsPositionsInsideUtf8SequencesOrUtf16SurrogatePairs() = runBlocking {
    val snapshot = StringSnapshot("a😀b")
    val utf8 = LspPositionMapper(snapshot, PositionEncodingKind.UTF8)
    val utf16 = LspPositionMapper(snapshot, PositionEncodingKind.UTF16)

    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { utf8.toEditorOffset(position(0, 2)) }
    }
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { utf16.toEditorOffset(position(0, 2)) }
    }
  }

  @Test
  fun rejectsByteOffsetsInsideUtf8Scalar() = runBlocking {
    val snapshot = StringSnapshot("a😀b")
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { snapshot.coordinateAt(TextOffset(2), TextCoordinateEncoding.UTF16) }
    }
  }

  private fun position(line: Int, character: Int) = Position().apply {
    this.line = line
    this.character = character
  }

  private class StringSnapshot(private val value: String) : DocumentSnapshot {
    private val bytes = value.toByteArray(Charsets.UTF_8)
    private val lines = value.split('\n')
    override val documentId = DocumentId("test")
    override val version = DocumentVersion(7)
    override val byteLength = bytes.size.toLong()
    override val lineCount = lines.size.toLong()
    override val metadata = DocumentMetadata()
    private var closed = false

    override suspend fun readBounded(range: TextRange, maxBytes: Int): TextChunk {
      checkOpen()
      require(range.end.byteOffset <= byteLength)
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt()
      val actualEnd = minOf(end, start + maxBytes)
      val decoded = decodeStrict(bytes.copyOfRange(start, actualEnd))
      val actualRange = TextRange(TextOffset(start.toLong()), TextOffset(actualEnd.toLong()))
      return TextChunk(actualRange, decoded, actualEnd == end)
    }

    override suspend fun offsetAt(coordinate: TextCoordinate): TextOffset {
      checkOpen()
      require(coordinate.line < lines.size)
      val line = lines[coordinate.line.toInt()]
      var consumedUnits = 0L
      var consumedBytes = 0L
      var index = 0
      while (index < line.length && consumedUnits < coordinate.column) {
        val codePoint = line.codePointAt(index)
        val charCount = Character.charCount(codePoint)
        val units = when (coordinate.encoding) {
          TextCoordinateEncoding.UTF8 -> String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size.toLong()
          TextCoordinateEncoding.UTF16 -> charCount.toLong()
          TextCoordinateEncoding.UTF32 -> 1L
        }
        require(consumedUnits + units <= coordinate.column) {
          "Coordinate splits a Unicode scalar or UTF-16 surrogate pair"
        }
        consumedUnits += units
        consumedBytes += String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
        index += charCount
      }
      require(consumedUnits == coordinate.column) { "Column exceeds logical line length" }
      val precedingBytes = lines.take(coordinate.line.toInt())
        .sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() + 1L }
      return TextOffset(precedingBytes + consumedBytes)
    }

    override suspend fun coordinateAt(
      offset: TextOffset,
      encoding: TextCoordinateEncoding,
    ): TextCoordinate {
      checkOpen()
      require(offset.byteOffset <= byteLength)
      val prefix = decodeStrict(bytes.copyOfRange(0, offset.byteOffset.toInt()))
      val line = prefix.count { it == '\n' }.toLong()
      val linePrefix = prefix.substringAfterLast('\n')
      val column = when (encoding) {
        TextCoordinateEncoding.UTF8 -> linePrefix.toByteArray(Charsets.UTF_8).size.toLong()
        TextCoordinateEncoding.UTF16 -> linePrefix.length.toLong()
        TextCoordinateEncoding.UTF32 -> linePrefix.codePointCount(0, linePrefix.length).toLong()
      }
      return TextCoordinate(line, column, encoding)
    }

    override fun close() = Unit

    private fun decodeStrict(source: ByteArray): String =
      Charsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(source))
        .toString()

    override fun close() {
      closed = true
    }

    private fun checkOpen() {
      check(!closed) { "Snapshot is closed" }
    }
  }
}
