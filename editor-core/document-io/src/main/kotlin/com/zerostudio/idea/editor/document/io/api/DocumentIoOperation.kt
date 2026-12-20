package com.zerostudio.idea.editor.document.io.api

import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

enum class DocumentIoStage {
  RESOLVING, OPENING, PROBING, DECODING, BUILDING, ENCODING, WRITING, SYNCING,
  COMMITTING, VERIFYING, RECOVERING, COMPLETED, FAILED, CANCELLED,
}

data class DocumentIoProgress(
  val operationId: String,
  val stage: DocumentIoStage,
  val completedBytes: Long = 0L,
  val totalBytes: Long? = null,
  val detail: String? = null,
) {
  init {
    require(completedBytes >= 0L)
    require(totalBytes == null || totalBytes >= 0L)
  }
}

fun interface DocumentIoProgressListener {
  fun onProgress(progress: DocumentIoProgress)
}

class DocumentIoOperation(
  val id: String = UUID.randomUUID().toString(),
  private val listener: DocumentIoProgressListener? = null,
) {
  private val completed = AtomicLong()
  fun report(stage: DocumentIoStage, deltaBytes: Long = 0L, totalBytes: Long? = null, detail: String? = null) {
    require(deltaBytes >= 0L)
    val value = completed.addAndGet(deltaBytes)
    listener?.onProgress(DocumentIoProgress(id, stage, value, totalBytes, detail))
  }
}