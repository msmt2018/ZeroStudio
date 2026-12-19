package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

data class RecoveryCheckpointRequest(
  val snapshot: DocumentSnapshot,
  val metadata: DocumentInitialMetadata,
  val sequence: Long,
  val sourceUri: String,
  val transactionId: String,
  val baseVersion: DocumentVersion,
  val resultVersion: DocumentVersion,
  val origin: EditOrigin,
)

class RecoveryJournalWriter(
  scope: CoroutineScope,
  private val store: RecoveryJournalStore,
  queueCapacity: Int = 256,
  private val groupCommitSize: Int = 16,
  private val onFailure: (Throwable) -> Unit = {},
  private val checkpointStore: RecoveryCheckpointStore? = null,
) {
  private sealed interface Command {
    data class Append(val record: RecoveryRecord) : Command
    data class FullReplacement(val request: RecoveryCheckpointRequest) : Command
    data class Flush(val completion: CompletableDeferred<Unit>) : Command
  }

  private val queue = Channel<Command>(queueCapacity)
  private val job: Job

  init {
    require(queueCapacity > 0 && groupCommitSize > 0)
    job = scope.launch {
      var pending = 0
      try {
        for (command in queue) {
          when (command) {
            is Command.Append -> {
              store.append(command.record)
              pending++
            }
            is Command.FullReplacement -> {
              val request = command.request
              try {
                val checkpoints = checkpointStore
                  ?: throw IllegalStateException("Recovery checkpoint store is not configured")
                val checkpoint = checkpoints.write(request.snapshot, request.metadata, request.sequence)
                store.append(
                  RecoveryRecord(
                    documentId = request.snapshot.documentId,
                    sourceUri = request.sourceUri,
                    sourceBaseRevision = request.metadata.resource.providerRevision,
                    sequence = request.sequence,
                    transactionId = request.transactionId,
                    baseVersion = request.baseVersion,
                    resultVersion = request.resultVersion,
                    origin = request.origin,
                    edits = emptyList(),
                    isFullReplacement = true,
                    fullReplacementCheckpoint = checkpoint.contentPath,
                  ),
                )
                pending++
              } finally {
                request.snapshot.close()
              }
            }
            is Command.Flush -> {
              try {
                store.sync()
                pending = 0
                command.completion.complete(Unit)
              } catch (failure: Throwable) {
                command.completion.completeExceptionally(failure)
                throw failure
              }
            }
          }
          if (pending >= groupCommitSize) {
            store.sync()
            pending = 0
          }
        }
        if (pending > 0) store.sync()
      } catch (cancelled: kotlinx.coroutines.CancellationException) {
        queue.close(cancelled)
        throw cancelled
      } catch (failure: Throwable) {
        onFailure(failure)
        queue.close(failure)
      }
    }
  }

  fun offer(record: RecoveryRecord): Boolean = queue.trySend(Command.Append(record)).isSuccess

  fun offerFullReplacement(request: RecoveryCheckpointRequest): Boolean =
    queue.trySend(Command.FullReplacement(request)).isSuccess

  suspend fun flush() {
    val completion = CompletableDeferred<Unit>()
    queue.send(Command.Flush(completion))
    completion.await()
  }

  suspend fun closeAndDrain() {
    queue.close()
    job.join()
    store.close()
  }
}