package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.api.EditorEventAdapter
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch

/**
 * Owns the committed-document source and its single EditorEventAdapter collector.
 *
 * The caller must create the source before opening the document stream and seed that stream from
 * source.initialRevision/source.initialSequence. The source registers its callback before sampling
 * that cursor, so racing commits are either included in the initial cursor or delivered afterward.
 * Stream generation replacement and snapshot recovery remain owned by the document/runtime registry.
 */
public class EditorDocumentFlowEventBinding(
  source: EditorDocumentCommittedTransactionSource,
  dispatcher: DocumentChangeDispatcher,
  ownerScope: CoroutineScope,
  onDispatchResult: suspend (DocumentStreamPublishResult) -> Unit = {},
  onFailure: (Throwable) -> Unit,
) : AutoCloseable {
  private val committedSource = source
  private val job: Job

  init {
    val adapter = EditorEventAdapter(
      documentId = DocumentId(source.documentId.value),
      source = source,
      dispatcher = dispatcher,
    )
    job = adapter.start(ownerScope, onDispatchResult)
    job.invokeOnCompletion { cause ->
      if (cause != null && cause !is CancellationException) {
        try {
          onFailure(cause)
        } catch (_: Exception) {
          // Failure reporting must not replace the original collector failure.
        }
      }
    }
  }

  override fun close() {
    job.cancel()
    committedSource.close()
  }

  /** Cancels collection, unregisters the document callback and waits for bounded tail cleanup. */
  public suspend fun closeAndJoin() {
    job.cancel()
    committedSource.close()
    job.join()
  }

  public val isActive: Boolean
    get() = job.isActive
}
