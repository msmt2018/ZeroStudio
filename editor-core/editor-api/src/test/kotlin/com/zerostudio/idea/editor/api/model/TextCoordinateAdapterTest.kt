package com.zerostudio.idea.editor.api.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertThrows
import org.junit.Test

class TextCoordinateAdapterTest {

  @Test
  fun utf16ColumnsMapToCanonicalUtf8Offsets() {
    val line = "A😀é"
    assertEquals(0, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 0, TextCoordinateEncoding.UTF16)))
    assertEquals(1, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 1, TextCoordinateEncoding.UTF16)))
    assertEquals(5, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 3, TextCoordinateEncoding.UTF16)))
    assertEquals(7, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 4, TextCoordinateEncoding.UTF16)))
  }

  @Test
  fun utf16RejectsColumnInsideSurrogatePair() {
    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.toUtf8ByteOffset("😀x", TextCoordinate(0, 1, TextCoordinateEncoding.UTF16))
    }
  }

  @Test
  fun utf8AndUtf32ColumnsAreSupported() {
    val line = "é😀"
    assertEquals(2, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 2, TextCoordinateEncoding.UTF8)))
    assertEquals(4, TextCoordinateAdapter.toUtf8ByteOffset(line, TextCoordinate(0, 1, TextCoordinateEncoding.UTF32)))
    assertEquals(2L, TextCoordinateAdapter.fromUtf8ByteOffset(line, 6, TextCoordinateEncoding.UTF32).column)
  }

  @Test
  fun reverseMappingRejectsByteOffsetInsideScalar() {
    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.fromUtf8ByteOffset("é", 1, TextCoordinateEncoding.UTF16)
    }
  }

  @Test
  fun reverseMappingReturnsColumnInRequestedEncoding() {
    val line = "A😀é"
    assertEquals(3L, TextCoordinateAdapter.fromUtf8ByteOffset(line, 5, TextCoordinateEncoding.UTF16).column)
    assertEquals(2L, TextCoordinateAdapter.fromUtf8ByteOffset(line, 5, TextCoordinateEncoding.UTF32).column)
    assertEquals(5L, TextCoordinateAdapter.fromUtf8ByteOffset(line, 5, TextCoordinateEncoding.UTF8).column)
  }

  @Test
  fun malformedUtf16IsRejectedWhenTheMalformedScalarIsTraversed() {
    val malformed = String(charArrayOf(0xD800.toChar()))

    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.toUtf8ByteOffset(
        malformed,
        TextCoordinate(0, 1, TextCoordinateEncoding.UTF16),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.fromUtf8ByteOffset(
        malformed,
        1,
        TextCoordinateEncoding.UTF16,
      )
    }
  }

  @Test
  fun emptyLineMapsOnlyItsStartAndEndBoundary() {
    assertEquals(
      0,
      TextCoordinateAdapter.toUtf8ByteOffset(
        "",
        TextCoordinate(0, 0, TextCoordinateEncoding.UTF16),
      ),
    )
    assertEquals(
      0L,
      TextCoordinateAdapter.fromUtf8ByteOffset(
        "",
        0,
        TextCoordinateEncoding.UTF16,
      ).column,
    )
    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.toUtf8ByteOffset(
        "",
        TextCoordinate(0, 1, TextCoordinateEncoding.UTF16),
      )
    }
    assertThrows(IllegalArgumentException::class.java) {
      TextCoordinateAdapter.fromUtf8ByteOffset(
        "",
        1,
        TextCoordinateEncoding.UTF16,
      )
    }
  }
}
