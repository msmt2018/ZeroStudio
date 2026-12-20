package com.zerostudio.idea.editor.document.io.benchmark

import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.api.document.TextEdit
import com.zerostudio.idea.editor.api.model.*
import com.zerostudio.idea.editor.document.io.recovery.RecoveryJournalCodec
import com.zerostudio.idea.editor.document.io.recovery.RecoveryRecord
import com.zerostudio.idea.editor.document.io.internal.IoMetricsRecorder
import org.junit.Assert.assertTrue
import org.junit.Test

class RecoveryBenchmark {
  @Test fun recordsJournalFrameEncodingCost() {
    val record = RecoveryRecord(
      DocumentId("benchmark"), "memory:benchmark", null, 1, "benchmark-tx",
      DocumentVersion(0), DocumentVersion(1), EditOrigin.USER,
      listOf(TextEdit(TextRange(TextOffset(0), TextOffset(0)), "payload")),
    )
    val codec = RecoveryJournalCodec()
    val metrics = IoMetricsRecorder()
    val start = System.nanoTime()
    val bytes = codec.encode(record)
    metrics.record("recovery-encode", System.nanoTime() - start, bytes.size.toLong())
    assertTrue(metrics.snapshot().getValue("recovery-encode").totalBytes > 0L)
  }
}