package com.zerostudio.idea.editor.document.io.benchmark

import com.zerostudio.idea.editor.document.io.encoding.TextEncoderPipeline
import com.zerostudio.idea.editor.api.model.TextBom
import com.zerostudio.idea.editor.document.io.internal.IoMetricsRecorder
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.OutputStream
import java.nio.charset.StandardCharsets

class DocumentSaveBenchmark {
  @Test fun recordsEncoderThroughputWithoutRetainingOutput() {
    var bytes = 0L
    val sink = object : OutputStream() {
      override fun write(value: Int) { bytes++ }
      override fun write(buffer: ByteArray, offset: Int, length: Int) { bytes += length }
    }
    val text = "ZeroStudio-你好\n".repeat(100_000)
    val metrics = IoMetricsRecorder()
    val start = System.nanoTime()
    val session = TextEncoderPipeline().session(sink, StandardCharsets.UTF_8, TextBom.NONE)
    session.write(text)
    session.finish()
    metrics.record("encode", System.nanoTime() - start, bytes)
    assertTrue(metrics.snapshot().getValue("encode").totalBytes > 0L)
  }
}