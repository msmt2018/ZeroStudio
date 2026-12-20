package com.zerostudio.idea.editor.document.io.internal

import com.zerostudio.idea.editor.document.io.api.DocumentIoStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Shared runtime dependencies for document I/O. Hosts should construct one instance and inject it
 * into providers, codecs, recovery stores and observers to keep dispatch and telemetry consistent.
 */
class DocumentIoRuntime(
  val dispatchers: IoDispatcher = IoDispatcher(),
  val metrics: IoMetricsRecorder = IoMetricsRecorder(),
  val traceSink: IoTraceSink = NoOpIoTraceSink,
) {
  suspend fun <T> execute(
    stage: DocumentIoStage,
    dispatcher: CoroutineDispatcher = dispatchers.read,
    documentId: String? = null,
    providerId: String? = null,
    operationId: String = UUID.randomUUID().toString(),
    bytes: (T) -> Long = { 0L },
    block: suspend () -> T,
  ): T {
    val started = System.nanoTime()
    traceSink.record(
      IoTraceEvent(operationId, documentId, providerId, stage, 0L, 0L, IoTraceEvent.Outcome.STARTED),
    )
    return try {
      val result = withContext(dispatcher) { block() }
      val elapsed = (System.nanoTime() - started).coerceAtLeast(0L)
      val transferred = bytes(result).coerceAtLeast(0L)
      metrics.record(stage.name, elapsed, transferred, failed = false)
      traceSink.record(
        IoTraceEvent(operationId, documentId, providerId, stage, elapsed, transferred, IoTraceEvent.Outcome.SUCCEEDED),
      )
      result
    } catch (cancelled: CancellationException) {
      val elapsed = (System.nanoTime() - started).coerceAtLeast(0L)
      metrics.record(stage.name, elapsed, failed = true)
      traceSink.record(
        IoTraceEvent(operationId, documentId, providerId, stage, elapsed, 0L, IoTraceEvent.Outcome.CANCELLED),
      )
      throw cancelled
    } catch (failure: Throwable) {
      val elapsed = (System.nanoTime() - started).coerceAtLeast(0L)
      metrics.record(stage.name, elapsed, failed = true)
      traceSink.record(
        IoTraceEvent(
          operationId, documentId, providerId, stage, elapsed, 0L,
          IoTraceEvent.Outcome.FAILED, failure.javaClass.simpleName.take(128),
        ),
      )
      throw failure
    }
  }
}
