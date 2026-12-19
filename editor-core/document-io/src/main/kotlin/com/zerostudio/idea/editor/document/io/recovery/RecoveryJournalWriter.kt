package com.zerostudio.idea.editor.document.io.recovery

import com.zerostudio.idea.editor.api.document.DocumentSnapshot
import com.zerostudio.idea.editor.api.document.EditOrigin
import com.zerostudio.idea.editor.document.io.load.DocumentInitialMetadata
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
    data class ClearIfVersion(val version: DocumentVersion, val completion: CompletableDeferred<Boolean>) : Command
    data class Flush(val completion: CompletableDeferred<Unit>) : Command
  }

  private val queue = Channel<Command>(queueCapacity)
  private val job: Job

  init {
    require(queueCapacity > 0 && groupCommitSize > 0)
    job = scope.launch {
      var pending = 0
      var lastVersion: DocumentVersion? = null
      var lastSequence: Long? = null
      try {
        val tail = store.lastRecord()
        lastVersion = tail?.resultVersion
        lastSequence = tail?.sequence
        for (command in queue) {
          when (command) {
            is Command.Append -> {
              if (lastVersion != null && command.record.baseVersion != lastVersion) {
                throw IllegalStateException("Recovery journal version gap before sequence ${command.record.sequence}")
              }
              if (lastSequence != null && command.record.sequence != lastSequence!! + 1L) {
                throw IllegalStateException("Recovery journal sequence gap before sequence ${command.record.sequence}")
              }
              store.append(command.record)
              lastVersion = command.record.resultVersion
              lastSequence = command.record.sequence
              pending++
            }
            is Command.FullReplacement -> {
              val request = command.request
              try {
                if (lastVersion != null && request.baseVersion != lastVersion) {
                  throw IllegalStateException("Recovery journal version gap before full-replacement checkpoint")
                }
                if (lastSequence != null && request.sequence != lastSequence!! + 1L) {
                  throw IllegalStateException("Recovery journal sequence gap before full-replacement checkpoint")
                }
                val checkpoints = checkpointStore
                  ?: throw IllegalStateException("Recovery checkpoint store is not configured")
                val checkpoint = checkpoints.write(request.snapshot, request.metadata, request.sequence)
                try {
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
                  lastVersion = request.resultVersion
                  lastSequence = request.sequence
                  pending++
                } catch (failure: Throwable) {
                  checkpoints.delete(checkpoint)
                  throw failure
                }
              } finally {
                request.snapshot.close()
              }
            }
            is Command.ClearIfVersion -> {
              try {
                val cleared = lastVersion == command.version
                if (cleared) {
                  store.sync()
                  store.delete()
                  pending = 0
                }
                command.completion.complete(cleared)
              } catch (failure: Throwable) {
                command.completion.completeExceptionally(failure)
                throw failure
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
        runCatching { onFailure(failure) }
        queue.close(failure)
      }
    }
  }

  fun offer(record: RecoveryRecord): Boolean = queue.trySend(Command.Append(record)).isSuccess

  fun offerFullReplacement(request: RecoveryCheckpointRequest): Boolean =
    queue.trySend(Command.FullReplacement(request)).isSuccess

  suspend fun clearIfVersion(version: DocumentVersion): Boolean {
    val completion = CompletableDeferred<Boolean>()
    queue.send(Command.ClearIfVersion(version, completion))
    return completion.await()
  }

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