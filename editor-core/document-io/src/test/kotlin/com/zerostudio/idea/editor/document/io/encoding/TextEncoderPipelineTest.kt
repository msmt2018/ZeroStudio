package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class TextEncoderPipelineTest {
  @Test fun encodesAcrossMultipleChunksAndCountsBom() {
    val output = ByteArrayOutputStream()
    val session = TextEncoderPipeline(outputBufferBytes = 8).session(output, StandardCharsets.UTF_8, TextBom.UTF_8)
    session.write("first")
    session.write("你好")
    session.finish()
    assertEquals(output.size().toLong(), session.bytesWritten)
    assertEquals(3, BomCodec.byteLength(TextBom.UTF_8))
    assertEquals("first你好", BomCodec.strip(java.io.ByteArrayInputStream(output.toByteArray()), TextBom.UTF_8).readBytes().toString(Charsets.UTF_8))
  }
}
