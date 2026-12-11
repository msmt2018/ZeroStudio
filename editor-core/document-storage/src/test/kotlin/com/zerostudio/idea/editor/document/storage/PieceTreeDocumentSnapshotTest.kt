package com.zerostudio.idea.editor.document.storage

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.TextCoordinate
import com.zerostudio.idea.editor.api.model.TextCoordinateEncoding
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PieceTreeDocumentSnapshotTest {

  @Test
  fun readsUtf8BoundedRangesWithoutSplittingUnicodeScalars() = runBlocking {
    val storage = PieceTreeDocumentBuffer.fromText("A😀é\nZ")
    try {
      val indexed = storage.snapshotWithCoordinateIndex()
      val snapshot = PieceTreeDocumentSnapshot(DocumentId("snapshot-test"), indexed)
      try {
        assertEquals(9L, snapshot.byteLength)

        val emoji = snapshot.read(
          TextRange(TextOffset(1), TextOffset(5)),
          maxBytes = 4,
        )
        assertEquals("😀", emoji.text)
        assertEquals(4L, emoji.range.length)
        assertTrue(emoji.isComplete)

        val bounded = snapshot.read(
          TextRange(TextOffset(1), TextOffset(8)),
          maxBytes = 6,
        )
        assertEquals("😀é", bounded.text)
        assertEquals(6L, bounded.range.length)
        assertFalse(bounded.isComplete)

        val tooSmallForScalar = snapshot.read(
          TextRange(TextOffset(1), TextOffset(5)),
          maxBytes = 3,
        )
        assertEquals("", tooSmallForScalar.text)
        assertEquals(0L, tooSmallForScalar.range.length)
        assertFalse(tooSmallForScalar.isComplete)
      } finally {
        snapshot.close()
      }
    } finally {
      storage.close()
    }
  }

  @Test
  fun mapsUtf8Utf16AndUtf32CoordinatesThroughSnapshot() = runBlocking {
    val storage = PieceTreeDocumentBuffer.fromText("A😀é\nZ")
    try {
      val snapshot = PieceTreeDocumentSnapshot(
        DocumentId("coordinate-test"),
        storage.snapshotWithCoordinateIndex(),
      )
      try {
        assertEquals(
          TextOffset(5),
          snapshot.offsetAt(TextCoordinate(0, 3, TextCoordinateEncoding.UTF16)),
        )
        assertEquals(
          TextOffset(5),
          snapshot.offsetAt(TextCoordinate(0, 2, TextCoordinateEncoding.UTF32)),
        )
        assertEquals(
          TextOffset(5),
          snapshot.offsetAt(TextCoordinate(0, 5, TextCoordinateEncoding.UTF8)),
        )
        assertEquals(
          TextCoordinate(0, 2, TextCoordinateEncoding.UTF32),
          snapshot.coordinateAt(TextOffset(5), TextCoordinateEncoding.UTF32),
        )
      } finally {
        snapshot.close()
      }
    } finally {
      storage.close()
    }
  }

  @Test
  fun rejectsCoordinatesInsideUnicodeScalarsAndReadsAfterClose() = runBlocking {
    val storage = PieceTreeDocumentBuffer.fromText("😀")
    try {
      val snapshot = PieceTreeDocumentSnapshot(
        DocumentId("boundary-test"),
        storage.snapshotWithCoordinateIndex(),
      )
      assertThrows(IllegalArgumentException::class.java) {
        runBlocking {
          snapshot.offsetAt(TextCoordinate(0, 1, TextCoordinateEncoding.UTF16))
        }
      }
      assertThrows(IllegalArgumentException::class.java) {
        runBlocking {
          snapshot.coordinateAt(TextOffset(2), TextCoordinateEncoding.UTF8)
        }
      }
      snapshot.close()
      assertThrows(IllegalStateException::class.java) {
        runBlocking {
          snapshot.read(TextRange(TextOffset(0), TextOffset(4)))
        }
      }
    } finally {
      storage.close()
    }
  }
}
