package com.zerostudio.idea.editor.document.io.internal

import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DocumentIoRuntimeTest {
  @Test
  fun recordsMetricsAndRedactedTraceForSuccessfulOperation() = runBlocking {
    val events = ArrayList<IoTraceEvent>()
    val metrics = IoMetricsRecorder()
    val runtime = DocumentIoRuntime(
      dispatchers = IoDispatcher(
        read = Dispatchers.Unconfined,
        write = Dispatchers.Unconfined,
        codec = Dispatchers.Unconfined,
      ),
      metrics = metrics,
      traceSink = IoTraceSink { events += it },
    )

    val result = runtime.execute(
      stage = DocumentIoStage.VERIFYING,
      dispatcher = runtime.dispatchers.read,
      documentId = "document-test",
      providerId = "test-provider",
      bytes = { it },
    ) { 17L }

    assertEquals(17L, result)
    assertEquals(1L, metrics.snapshot().getValue(DocumentIoStage.VERIFYING.name).operationCount)
    assertEquals(17L, metrics.snapshot().getValue(DocumentIoStage.VERIFYING.name).totalBytes)
    assertEquals(IoTraceEvent.Outcome.STARTED, events.first().outcome)
    assertEquals(IoTraceEvent.Outcome.SUCCEEDED, events.last().outcome)
    assertTrue(events.all { it.documentId == "document-test" && it.providerId == "test-provider" })
  }
}
