package com.zerostudio.idea.editor.document.io.encoding

import com.zerostudio.idea.editor.api.model.TextBom
import java.io.InputStream
import java.io.OutputStream

object BomCodec {
  fun byteLength(bom: TextBom): Int = when (bom) {
    TextBom.NONE, TextBom.OTHER -> 0
    TextBom.UTF_8 -> 3
    TextBom.UTF_16_BE, TextBom.UTF_16_LE -> 2
    TextBom.UTF_32_BE, TextBom.UTF_32_LE -> 4
  }

  fun strip(input: InputStream, bom: TextBom): InputStream {
    var remaining = byteLength(bom)
    while (remaining > 0) {
      val skipped = input.skip(remaining.toLong()).toInt()
      if (skipped > 0) remaining -= skipped
      else {
        if (input.read() < 0) break
        remaining--
      }
    }
    return input
  }

  fun write(output: OutputStream, bom: TextBom) {
    when (bom) {
      TextBom.NONE, TextBom.OTHER -> Unit
      TextBom.UTF_8 -> output.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
      TextBom.UTF_16_BE -> output.write(byteArrayOf(0xFE.toByte(), 0xFF.toByte()))
      TextBom.UTF_16_LE -> output.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))
      TextBom.UTF_32_BE -> output.write(byteArrayOf(0x00, 0x00, 0xFE.toByte(), 0xFF.toByte()))
      TextBom.UTF_32_LE -> output.write(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x00))
    }
  }
}