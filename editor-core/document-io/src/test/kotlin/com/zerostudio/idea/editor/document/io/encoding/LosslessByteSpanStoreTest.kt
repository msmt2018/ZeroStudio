package com.zerostudio.idea.editor.document.io.encoding

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LosslessByteSpanStoreTest {
  @Test fun preservesOpaqueBytesWithinExplicitBudget() {
    val store = LosslessByteSpanStore(4)
    store.append(10, byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
    assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xFE.toByte()), store.find(11)?.copyBytes())
    assertThrows(IllegalStateException::class.java) { store.append(12, byteArrayOf(1, 2, 3)) }
  }
}