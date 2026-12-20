package com.zerostudio.idea.editor.document.io.external

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.editor.api.model.DocumentId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** Document-scoped polling fallback. Provider-native observers remain owned by ExternalChangeSourceRegistry. */
class ExternalObservationScheduler(
  private val scope: CoroutineScope,
  private val monitor: ExternalDocumentChangeMonitor,
) : AutoCloseable {
  private val jobs = ConcurrentHashMap<DocumentId, Job>()

  fun start(
    document: EditorDocument,
    policy: ExternalObservationPolicy,
    onChange: suspend (com.zerostudio.idea.editor.api.document.ExternalDocumentChange) -> Unit,
    onFailure: (Throwable) -> Unit = {},
  ): Boolean {
    val interval = policy.pollIntervalMillis ?: return false
    val next = scope.launch {
      while (isActive) {
        delay(interval)
        try {
          monitor.check(document)?.let { onChange(it) }
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (failure: Throwable) {
          runCatching { onFailure(failure) }
        }
      }
    }
    jobs.put(document.id, next)?.cancel()
    next.invokeOnCompletion { jobs.remove(document.id, next) }
    return true
  }

  fun stop(documentId: DocumentId): Boolean = jobs.remove(documentId)?.let {
    it.cancel()
    true
  } ?: false

  fun activeDocumentCount(): Int = jobs.size

  override fun close() {
    jobs.values.forEach(Job::cancel)
    jobs.clear()
  }
}
