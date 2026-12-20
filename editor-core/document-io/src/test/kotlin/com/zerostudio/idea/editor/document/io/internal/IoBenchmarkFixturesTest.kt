package com.zerostudio.idea.editor.document.io.internal

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class IoBenchmarkFixturesTest {
  @Test fun repeatedBytesProducesExactLengthAndContent() {
    val input = IoBenchmarkFixtures.repeatedBytes(byteArrayOf(1, 2), 3)
    assertArrayEquals(byteArrayOf(1, 2, 1, 2, 1, 2), input.readBytes())
  }
}