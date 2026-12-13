package com.zerostudio.idea.editor.document.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import x.github.module.piecetable.common.EndOfLine
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation

class PieceTreeUtf8CoordinateIndexTest {
  @Test
  fun mapsUtf8Utf16AndUtf32ColumnsWithoutTruncatingOffsets() {
    val buffer = PieceTreeDocumentBuffer.fromText("a\n😀\nz", defaultEol = EndOfLine.LF)
    try {
      val index = buffer.createUtf8CoordinateIndex()

      assertEquals(6L, index.offsetAt(1, 2, PieceTreeCoordinateEncoding.UTF16))
      assertEquals(6L, index.offsetAt(1, 1, PieceTreeCoordinateEncoding.UTF32))
      assertEquals(6L, index.offsetAt(1, 4, PieceTreeCoordinateEncoding.UTF8))
      assertEquals(
        PieceTreeTextCoordinate(1, 2, PieceTreeCoordinateEncoding.UTF16),
        index.coordinateAt(6L, PieceTreeCoordinateEncoding.UTF16),
      )
      assertEquals(
        PieceTreeTextCoordinate(2, 0, PieceTreeCoordinateEncoding.UTF8),
        index.coordinateAt(7L, PieceTreeCoordinateEncoding.UTF8),
      )
    } finally {
      buffer.close()
    }
  }

  @Test
  fun rejectsOffsetsAndColumnsInsideUnicodeScalars() {
    val buffer = PieceTreeDocumentBuffer.fromText("😀")
    try {
      val index = buffer.createUtf8CoordinateIndex()

      assertThrows(IllegalArgumentException::class.java) {
        index.coordinateAt(1L, PieceTreeCoordinateEncoding.UTF16)
      }
      assertThrows(IllegalArgumentException::class.java) {
        index.offsetAt(0, 1, PieceTreeCoordinateEncoding.UTF16)
      }
    } finally {
      buffer.close()
    }
  }

  @Test
  fun rejectsOffsetsInsideCrLfTerminator() {
    val buffer = PieceTreeDocumentBuffer.fromText("x\r\ny", defaultEol = EndOfLine.CRLF)
    try {
      val index = buffer.createUtf8CoordinateIndex()

      assertEquals(
        PieceTreeTextCoordinate(0, 1, PieceTreeCoordinateEncoding.UTF8),
        index.coordinateAt(1L, PieceTreeCoordinateEncoding.UTF8),
      )
      assertThrows(IllegalArgumentException::class.java) {
        index.coordinateAt(2L, PieceTreeCoordinateEncoding.UTF8)
      }
      assertEquals(
        PieceTreeTextCoordinate(1, 0, PieceTreeCoordinateEncoding.UTF8),
        index.coordinateAt(3L, PieceTreeCoordinateEncoding.UTF8),
      )
    } finally {
      buffer.close()
    }
  }

  @Test
  fun sparseCheckpointsResolveLinesBeyondFirstCheckpoint() {
    val lineCount = 600
    val buffer = PieceTreeDocumentBuffer.fromText(
      (0 until lineCount).joinToString("\n") { "😀" },
      defaultEol = EndOfLine.LF,
    )
    try {
      val index = buffer.createUtf8CoordinateIndex()
      val expectedByteOffset = 5L * 512L

      assertEquals(
        expectedByteOffset,
        index.offsetAt(512, 0, PieceTreeCoordinateEncoding.UTF8),
      )
      assertEquals(
        PieceTreeTextCoordinate(512, 0, PieceTreeCoordinateEncoding.UTF8),
        index.coordinateAt(expectedByteOffset, PieceTreeCoordinateEncoding.UTF8),
      )
    } finally {
      buffer.close()
    }
  }

  @Test
  fun snapshotBoundIndexRemainsStableAfterSubsequentEdits() {
    val buffer = PieceTreeDocumentBuffer.fromText("a\n😀\nz", defaultEol = EndOfLine.LF)
    try {
      val captured = buffer.snapshotWithCoordinateIndex()
      buffer.applyEdits(
        listOf(SingleEditOperation(Range(1, 1, 1, 1), "x")),
      )

      assertEquals(
        6L,
        captured.coordinateIndex.offsetAt(1, 2, PieceTreeCoordinateEncoding.UTF16),
      )
      assertEquals(
        PieceTreeTextCoordinate(1, 2, PieceTreeCoordinateEncoding.UTF16),
        captured.coordinateIndex.coordinateAt(6L, PieceTreeCoordinateEncoding.UTF16),
      )
      assertEquals(
        7L,
        buffer.createUtf8CoordinateIndex().offsetAt(1, 2, PieceTreeCoordinateEncoding.UTF16),
      )
    } finally {
      buffer.close()
    }
  }

  @Test
  fun indexRejectsReadsAfterDocumentVersionChanges() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val index = buffer.createUtf8CoordinateIndex()
      buffer.applyEdits(
        listOf(SingleEditOperation(Range(1, 1, 1, 1), "x")),
      )

      assertThrows(IllegalStateException::class.java) {
        index.offsetAt(0, 0, PieceTreeCoordinateEncoding.UTF8)
      }
    } finally {
      buffer.close()
    }
  }
}
