package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import x.github.module.piecetable.common.EndOfLine
import x.github.module.piecetable.common.Range
import x.github.module.piecetable.common.SingleEditOperation

class DocumentCoordinateBridgeTest {
  @Test
  fun convertsByteAndUtf16OffsetsAcrossSupplementaryScalarAndCrLf() {
    val buffer = PieceTreeDocumentBuffer.fromText("a😀\r\nb", defaultEol = EndOfLine.CRLF)
    try {
      val index = buffer.createUtf8CoordinateIndex()
      val bridge = DocumentCoordinateBridge(
        DocumentId("coordinate-test"),
        DocumentVersion(index.version.toLong()),
        index,
      )

      assertEquals(3, bridge.toPieceTreeUtf16Offset(TextOffset(5L)))
      assertEquals(TextOffset(5L), bridge.toDocumentByteOffset(3))
      assertEquals(TextOffset(7L), bridge.toDocumentByteOffset(5))
    } finally {
      buffer.close()
    }
  }

  @Test
  fun convertsAllExplicitColumnEncodingsWithoutImplicitUnitMixing() {
    val buffer = PieceTreeDocumentBuffer.fromText("a😀z")
    try {
      val index = buffer.createUtf8CoordinateIndex()
      val bridge = DocumentCoordinateBridge(
        DocumentId("coordinate-test"),
        DocumentVersion(index.version.toLong()),
        index,
      )

      assertEquals(
        TextOffset(5L),
        bridge.toDocumentByteOffset(TextCoordinate(0L, 3L, TextCoordinateEncoding.UTF16)),
      )
      assertEquals(
        TextOffset(5L),
        bridge.toDocumentByteOffset(TextCoordinate(0L, 2L, TextCoordinateEncoding.UTF32)),
      )
      assertEquals(
        TextCoordinate(0L, 3L, TextCoordinateEncoding.UTF16),
        bridge.toDocumentCoordinate(TextOffset(5L), TextCoordinateEncoding.UTF16),
      )
    } finally {
      buffer.close()
    }
  }

  @Test
  fun rejectsScalarAndCrLfInteriorOffsets() {
    val buffer = PieceTreeDocumentBuffer.fromText("😀\r\nx", defaultEol = EndOfLine.CRLF)
    try {
      val index = buffer.createUtf8CoordinateIndex()
      val bridge = DocumentCoordinateBridge(
        DocumentId("coordinate-test"),
        DocumentVersion(index.version.toLong()),
        index,
      )

      assertThrows(IllegalArgumentException::class.java) {
        bridge.toPieceTreeUtf16Offset(TextOffset(1L))
      }
      assertThrows(IllegalArgumentException::class.java) {
        bridge.toDocumentByteOffset(1)
      }
      assertThrows(IllegalArgumentException::class.java) {
        bridge.toDocumentByteOffset(3)
      }
    } finally {
      buffer.close()
    }
  }

  @Test
  fun rejectsAStaleCoordinateIndexAfterCommit() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val index = buffer.createUtf8CoordinateIndex()
      val bridge = DocumentCoordinateBridge(
        DocumentId("coordinate-test"),
        DocumentVersion(index.version.toLong()),
        index,
      )
      buffer.applyEdits(listOf(SingleEditOperation(Range(1, 1, 1, 1), "x")))

      assertThrows(IllegalStateException::class.java) {
        bridge.toPieceTreeUtf16Offset(TextOffset(0L))
      }
    } finally {
      buffer.close()
    }
  }

  @Test
  fun rejectsMismatchedDocumentVersionAtConstruction() {
    val buffer = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val index = buffer.createUtf8CoordinateIndex()
      assertThrows(IllegalArgumentException::class.java) {
        DocumentCoordinateBridge(
          DocumentId("coordinate-test"),
          DocumentVersion(index.version.toLong() + 1L),
          index,
        )
      }
    } finally {
      buffer.close()
    }
  }
}
