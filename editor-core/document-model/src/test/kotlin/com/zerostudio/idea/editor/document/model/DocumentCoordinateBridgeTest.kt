package com.zerostudio.idea.editor.document.model

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.document.storage.PieceTreeDocumentBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentCoordinateBridgeTest {
  @Test
  fun mapsUtf8OffsetsToPieceTreeUtf16OffsetsWithoutTruncation() {
    val storage = PieceTreeDocumentBuffer.fromText("A😀B")
    try {
      val version = DocumentVersion(storage.version.toLong())
      val bridge = DocumentCoordinateBridge(DocumentId("coordinate:test"), storage)

      assertEquals(1, bridge.toPieceTreeOffset(version, TextOffset(1L)).utf16Offset)
      assertEquals(3, bridge.toPieceTreeOffset(version, TextOffset(5L)).utf16Offset)

      val range = bridge.toPieceTreeRange(
        version,
        TextRange(TextOffset(1L), TextOffset(5L)),
      )
      assertEquals(1, range.startUtf16Offset)
      assertEquals(3, range.endUtf16Offset)
      assertEquals(version, range.documentVersion)
    } finally {
      storage.close()
    }
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsByteOffsetInsideUtf8Scalar() {
    val storage = PieceTreeDocumentBuffer.fromText("😀")
    try {
      val bridge = DocumentCoordinateBridge(DocumentId("coordinate:scalar"), storage)
      bridge.toPieceTreeOffset(DocumentVersion(storage.version.toLong()), TextOffset(2L))
    } finally {
      storage.close()
    }
  }

  @Test(expected = IllegalStateException::class)
  fun rejectsIndexFromAnotherDocumentVersion() {
    val storage = PieceTreeDocumentBuffer.fromText("abc")
    try {
      val originalVersion = DocumentVersion(storage.version.toLong())
      storage.applyByteEdits(
        Math.toIntExact(originalVersion.value),
        listOf(
          com.zerostudio.idea.editor.api.document.TextEdit(
            TextRange(TextOffset(0L), TextOffset(1L)),
            "z",
          ),
        ),
      )
      DocumentCoordinateBridge(DocumentId("coordinate:stale"), storage)
        .toPieceTreeOffset(originalVersion, TextOffset(0L))
    } finally {
      storage.close()
    }
  }
}
