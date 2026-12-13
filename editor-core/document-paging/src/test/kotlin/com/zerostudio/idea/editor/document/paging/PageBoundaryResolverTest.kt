package com.zerostudio.idea.editor.document.paging

import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageBoundaryResolverTest {
  private val resolver = PageBoundaryResolver()

  @Test fun advancesStartAndRetreatsEndAcrossUtf8ContinuationBytes() {
    val bytes = "A€B".toByteArray(Charsets.UTF_8)
    val range = resolver.resolve(bytes, 100L, TextRange(TextOffset(102L), TextOffset(104L)))
    assertEquals(TextRange(TextOffset(104L), TextOffset(104L)), range)
  }

  @Test fun avoidsSplittingCrLfAtEitherEndpoint() {
    val bytes = "A\r\nB".toByteArray(Charsets.UTF_8)
    val start = resolver.resolve(bytes, 0L, TextRange(TextOffset(2L), TextOffset(4L)))
    val end = resolver.resolve(bytes, 0L, TextRange(TextOffset(0L), TextOffset(2L)))
    assertEquals(TextRange(TextOffset(3L), TextOffset(4L)), start)
    assertEquals(TextRange(TextOffset(0L), TextOffset(1L)), end)
  }

  @Test fun rejectsEmptyOrFullyConsumedWindow() {
    val bytes = "€".toByteArray(Charsets.UTF_8)
    assertNull(resolver.resolve(bytes, 0L, TextRange(TextOffset(1L), TextOffset(2L))))
    assertNull(resolver.resolve(bytes, 0L, TextRange(TextOffset(0L), TextOffset(0L))))
  }

  @Test fun validatesRequestedRangeAgainstSuppliedWindow() {
    val bytes = byteArrayOf(0x41)
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      resolver.resolve(bytes, 5L, TextRange(TextOffset(5L), TextOffset(7L)))
    }
  }
}
