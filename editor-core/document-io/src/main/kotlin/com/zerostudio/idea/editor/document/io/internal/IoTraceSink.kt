package com.zerostudio.idea.editor.document.io.internal

import com.zerostudio.idea.editor.document.io.api.DocumentIoStage

data class IoTraceEvent(
  val operationId: String,
  val documentId: String?,
  val providerId: String?,
  val stage: DocumentIoStage,
  val elapsedNanos: Long,
  val bytes: Long,
  val outcome: Outcome,
  val failureCategory: String? = null,
) {
  enum class Outcome { STARTED, SUCCEEDED, FAILED, CANCELLED }
  init {
    require(operationId.isNotBlank())
    require(elapsedNanos >= 0L && bytes >= 0L)
    require(failureCategory == null || failureCategory.length <= 128)
  }
}

/** Trace payload intentionally excludes URI, display name, text and credentials. */
fun interface IoTraceSink {
  fun record(event: IoTraceEvent)
}

object NoOpIoTraceSink : IoTraceSink {
  override fun record(event: IoTraceEvent) = Unit
}