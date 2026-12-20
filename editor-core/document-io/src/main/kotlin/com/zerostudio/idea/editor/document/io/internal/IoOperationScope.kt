package com.zerostudio.idea.editor.document.io.internal

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.CoroutineContext

/** Structured cancellation boundary for one document I/O operation. */
class IoOperationScope(
  parentContext: CoroutineContext,
  private val job: Job = Job(parentContext[Job]),
) : AutoCloseable {
  val context: CoroutineContext = parentContext.minusKey(Job) + job
  val isActive: Boolean get() = job.isActive

  suspend fun checkpoint() {
    currentCoroutineContext().ensureActive()
  }

  suspend fun <T> run(block: suspend CoroutineScope.() -> T): T =
    withContext(context, block)

  fun cancel(cause: CancellationException? = null) {
    job.cancel(cause)
  }

  override fun close() {
    job.cancel()
  }
}