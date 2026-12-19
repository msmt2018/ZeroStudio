package com.zerostudio.idea.editor.document.io.integration

import com.zerostudio.idea.editor.document.io.encoding.TextEncoderPipeline
import com.zerostudio.idea.editor.document.io.encoding.BomCodec
import com.zerostudio.idea.editor.api.model.TextBom
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class DocumentIoRoundTripTest {
  @Test fun preservesUtf8BomAndUnicodePayload() {
    val text = "ZeroStudio\n你好\n"
    val output = ByteArrayOutputStream()
    val session = TextEncoderPipeline().session(output, StandardCharsets.UTF_8, TextBom.UTF_8)
    session.write(text)
    session.finish()
    val input = BomCodec.strip(java.io.ByteArrayInputStream(output.toByteArray()), TextBom.UTF_8)
    assertEquals(text, input.readBytes().toString(StandardCharsets.UTF_8))
  }
}