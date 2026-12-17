package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.api.EditorEventAdapter
import com.zerostudio.idea.flow.event.editor.stream.DocumentChangeDispatcher
import com.zerostudio.idea.flow.event.editor.stream.DocumentStreamPublishResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job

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
    val expectedDocumentId = DocumentId(source.documentId.value)
    require(dispatcher.documentId == expectedDocumentId) {
      "DocumentChangeDispatcher belongs to a different document"
    }
    require(dispatcher.streamGeneration == source.streamGeneration) {
      "DocumentChangeDispatcher and committed source use different stream generations"
    }
    require(dispatcher.lastCommittedRevision == source.initialRevision) {
      "DocumentChangeStream must be seeded from the source initial revision"
    }
    require(dispatcher.lastCommittedSequence == source.initialSequence) {
      "DocumentChangeStream must be seeded from the source initial sequence"
    }
    val adapter = EditorEventAdapter(
      documentId = expectedDocumentId,
      source = source,
      dispatcher = dispatcher,
    )
    job = adapter.start(ownerScope, onDispatchResult)
    job.invokeOnCompletion { cause ->
      committedSource.close()
      if (cause != null && cause !is CancellationException) {
        try {
          onFailure(cause)
        } catch (_: Exception) {
          // Failure reporting must not replace the original collector failure.
        }
      }
    }
  }

  /** Stops new document callbacks; queued commits are drained before the adapter's bounded tail flush. */
  override fun close() {
    committedSource.close()
  }

  /** Gracefully drains queued committed records and waits for the adapter's bounded tail flush. */
  public suspend fun closeAndJoin() {
    committedSource.close()
    job.join()
  }

  /** Explicitly aborts collection; the adapter still attempts its bounded non-cancellable tail flush. */
  public suspend fun cancelAndJoin() {
    job.cancel()
    committedSource.close()
    job.join()
  }

  public val isActive: Boolean
    get() = job.isActive
}
