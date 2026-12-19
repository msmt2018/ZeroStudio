package com.zerostudio.idea.editor.document.paging

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossPageCarryStateTest {
  @Test fun acceptsIncompleteUtf8PrefixesAcrossScalarWidths() {
    CrossPageCarryState(byteArrayOf(0xC2.toByte()))
    CrossPageCarryState(byteArrayOf(0xE2.toByte(), 0x82.toByte()))
    CrossPageCarryState(byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x92.toByte()))
  }

  @Test fun retainsPendingCrAndBoundedParserAndTokenContinuation() {
    val state = CrossPageCarryState(
      pendingUtf8Bytes = byteArrayOf(0xE2.toByte(), 0x82.toByte()),
      pendingCarriageReturn = true,
      parserContinuation = byteArrayOf(1, 2, 3),
      tokenContinuation = byteArrayOf(4, 5),
      maximumParserContinuationBytes = 3,
      maximumTokenContinuationBytes = 2,
    )
    val copy = state.copyForNextPage()
    assertTrue(copy.pendingCarriageReturn)
    assertArrayEquals(state.pendingUtf8Bytes, copy.pendingUtf8Bytes)
    assertArrayEquals(state.parserContinuation, copy.parserContinuation)
    assertArrayEquals(state.tokenContinuation, copy.tokenContinuation)
    assertEquals(3, copy.parserContinuation.size)
  }

  @Test fun byteArraysUseContentValueSemantics() {
    val first = CrossPageCarryState(
      pendingUtf8Bytes = byteArrayOf(0xE2.toByte(), 0x82.toByte()),
      pendingCarriageReturn = true,
      parserContinuation = byteArrayOf(1, 2, 3),
      tokenContinuation = byteArrayOf(4, 5),
    )
    val equal = CrossPageCarryState(
      pendingUtf8Bytes = byteArrayOf(0xE2.toByte(), 0x82.toByte()),
      pendingCarriageReturn = true,
      parserContinuation = byteArrayOf(1, 2, 3),
      tokenContinuation = byteArrayOf(4, 5),
    )
    val different = equal.copy(tokenContinuation = byteArrayOf(4, 6))

    assertEquals(first, equal)
    assertEquals(first.hashCode(), equal.hashCode())
    assertTrue(first != different)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsContinuationExceedingBound() {
    CrossPageCarryState(parserContinuation = ByteArray(5), maximumParserContinuationBytes = 4)
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsInvalidUtf8Prefix() {
    CrossPageCarryState(byteArrayOf(0xC2.toByte(), 0x41))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsCompletedScalarAsCarry() {
    CrossPageCarryState(byteArrayOf(0xC2.toByte(), 0xA2.toByte()))
  }

  @Test(expected = IllegalArgumentException::class)
  fun rejectsSurrogateEncodingPrefix() {
    CrossPageCarryState(byteArrayOf(0xED.toByte(), 0xA0.toByte()))
  }
}
