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
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
  private val acceptedSequence = AtomicLong(0L)
  private val durableSequence = AtomicLong(0L)
  private val queuedCommands = AtomicInteger(0)
  @Volatile private var failureCategory: String? = null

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
        acceptedSequence.accumulateAndGet(lastSequence ?: 0L) { current, update -> maxOf(current, update) }
        durableSequence.set(lastSequence ?: 0L)
        for (command in queue) {
          queuedCommands.decrementAndGet()
          when (command) {
            is Command.Append -> {
              acceptedSequence.accumulateAndGet(command.record.sequence) { current, update -> maxOf(current, update) }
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
              acceptedSequence.accumulateAndGet(request.sequence) { current, update -> maxOf(current, update) }
              try {
                // Full-replacement checkpoints may re-anchor the version chain after a dropped
                // commit (when RecoveryCoordinator sets needsCheckpointAfterDrop), so only reject
                // version regression instead of failing on a forward version gap.
                if (lastVersion != null && request.baseVersion.value < lastVersion!!.value) {
                  throw IllegalStateException("Recovery journal version regression before full-replacement checkpoint")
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
                  durableSequence.set(lastSequence ?: durableSequence.get())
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
                durableSequence.set(lastSequence ?: durableSequence.get())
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
            durableSequence.set(lastSequence ?: durableSequence.get())
            pending = 0
          }
        }
        if (pending > 0) {
          store.sync()
          durableSequence.set(lastSequence ?: durableSequence.get())
        }
      } catch (cancelled: kotlinx.coroutines.CancellationException) {
        queue.close(cancelled)
        discardPending(cancelled)
        throw cancelled
      } catch (failure: Throwable) {
        failureCategory = failure.javaClass.simpleName.take(128)
        runCatching { onFailure(failure) }
        queue.close(failure)
        discardPending(failure)
      }
    }
  }

  private fun discardPending(cause: Throwable) {
    while (true) {
      val command = queue.tryReceive().getOrNull() ?: break
      when (command) {
        is Command.FullReplacement -> runCatching { command.request.snapshot.close() }
        is Command.ClearIfVersion -> command.completion.completeExceptionally(cause)
        is Command.Flush -> command.completion.completeExceptionally(cause)
        is Command.Append -> Unit
      }
      queuedCommands.decrementAndGet()
    }
  }

  fun offer(record: RecoveryRecord): Boolean {
    queuedCommands.incrementAndGet()
    val sent = queue.trySend(Command.Append(record)).isSuccess
    if (sent) {
      acceptedSequence.accumulateAndGet(record.sequence) { current, update -> maxOf(current, update) }
    } else {
      queuedCommands.decrementAndGet()
      failureCategory = "QueueSaturated"
    }
    return sent
  }

  fun offerFullReplacement(request: RecoveryCheckpointRequest): Boolean {
    queuedCommands.incrementAndGet()
    val sent = queue.trySend(Command.FullReplacement(request)).isSuccess
    if (sent) {
      acceptedSequence.accumulateAndGet(request.sequence) { current, update -> maxOf(current, update) }
    } else {
      queuedCommands.decrementAndGet()
      failureCategory = "QueueSaturated"
    }
    return sent
  }

  fun durabilityState(): RecoveryDurabilityState = RecoveryDurabilityState(
    acceptedSequence = acceptedSequence.get(),
    durableSequence = durableSequence.get(),
    queueDepth = queuedCommands.get().coerceAtLeast(0),
    degraded = failureCategory != null,
    lastFailureCategory = failureCategory,
  )

  suspend fun clearIfVersion(version: DocumentVersion): Boolean {
    val completion = CompletableDeferred<Boolean>()
    queuedCommands.incrementAndGet()
    try {
      queue.send(Command.ClearIfVersion(version, completion))
    } catch (failure: Throwable) {
      queuedCommands.decrementAndGet()
      throw failure
    }
    return completion.await()
  }

  suspend fun flush() {
    val completion = CompletableDeferred<Unit>()
    queuedCommands.incrementAndGet()
    try {
      queue.send(Command.Flush(completion))
    } catch (failure: Throwable) {
      queuedCommands.decrementAndGet()
      throw failure
    }
    completion.await()
  }

  suspend fun closeAndDrain() {
    queue.close()
    job.join()
    store.close()
  }
}