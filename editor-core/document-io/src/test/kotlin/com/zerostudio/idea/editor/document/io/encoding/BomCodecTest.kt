package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class BomCodecTest {
  @Test fun stripsUtf8BomAndWritesItBack() {
    val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 65)
    assertArrayEquals(byteArrayOf(65), BomCodec.strip(ByteArrayInputStream(bytes), TextBom.UTF_8).readBytes())
    val output = ByteArrayOutputStream()
    BomCodec.write(output, TextBom.UTF_8)
    assertArrayEquals(bytes.copyOfRange(0, 3), output.toByteArray())
    assertEquals(3, BomCodec.byteLength(TextBom.UTF_8))
  }
}