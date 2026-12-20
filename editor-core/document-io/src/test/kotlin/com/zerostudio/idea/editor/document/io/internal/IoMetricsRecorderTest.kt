package com.zerostudio.idea.editor.document.io.internal

import org.junit.Assert.assertEquals
import org.junit.Test

class IoMetricsRecorderTest {
  @Test fun aggregatesStageMetricsWithoutContent() {
    val metrics = IoMetricsRecorder()
    metrics.record("decode", 100, 50)
    metrics.record("decode", 200, 70, failed = true)
    val result = metrics.snapshot().getValue("decode")
    assertEquals(2L, result.operationCount)
    assertEquals(300L, result.totalDurationNanos)
    assertEquals(120L, result.totalBytes)
    assertEquals(1L, result.failures)
  }
}