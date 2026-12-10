package com.zerostudio.idea.editor.api.lsp

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.TextChunk
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentMetadata
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextPosition
import com.zerostudio.idea.editor.api.model.TextRange
import org.eclipse.lsp4j.Position
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class LspPositionMapperTest {
  @Test
  fun roundTripsUtf16CoordinatesAndUtf8ByteOffsets() = runBlocking {
    val snapshot = StringSnapshot("a😀b\nc")
    val mapper = LspPositionMapper(snapshot)

    val emojiEnd = mapper.toEditorOffset(lsplspPosition(0, 3))
    assertEquals(5L, emojiEnd.byteOffset)
    assertEquals(lspPosition(0, 3), mapper.toLspPosition(emojiEnd))

    val secondLineStart = mapper.toEditorOffset(lsplspPosition(1, 0))
    assertEquals(7L, secondLineStart.byteOffset)
    assertEquals(lspPosition(1, 0), mapper.toLspPosition(secondLineStart))
  }

  private fun lspPosition(line: Int, character: Int) = Position().apply {
    this.line = line
    this.character = character
  }

  private class StringSnapshot(private val value: String) : DocumentSnapshot {
    private val bytes = value.toByteArray(Charsets.UTF_8)
    override val documentId = DocumentId("test")
    override val version = DocumentVersion(7)
    override val byteLength = bytes.size.toLong()
    override val lineCount = value.count { it == '\n' }.toLong() + 1L
    override val metadata = DocumentMetadata()

    override suspend fun read(range: TextRange): TextChunk {
      val start = range.start.byteOffset.toInt()
      val end = range.end.byteOffset.toInt()
      return TextChunk(range, bytes.copyOfRange(start, end).toString(Charsets.UTF_8), true)
    }

    override suspend fun offsetAt(position: TextPosition): TextOffset {
      val lines = value.split('\n')
      val line = lines[position.line.toInt()]
      val prefix = line.substring(0, position.columnUtf16)
      val bytesBefore = lines.take(position.line.toInt()).sumOf { it.toByteArray(Charsets.UTF_8).size + 1 } +
        prefix.toByteArray(Charsets.UTF_8).size
      return TextOffset(bytesBefore.toLong())
    }

    override suspend fun positionAt(offset: TextOffset): TextPosition {
      val prefix = bytes.copyOfRange(0, offset.byteOffset.toInt()).toString(Charsets.UTF_8)
      val line = prefix.count { it == '\n' }
      val column = prefix.substringAfterLast('\n').length
      return TextPosition(line.toLong(), column)
    }
  }
}
