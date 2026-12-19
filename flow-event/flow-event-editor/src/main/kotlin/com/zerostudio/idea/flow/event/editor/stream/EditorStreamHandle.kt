package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.processor.ChangeApplyResult
import com.zerostudio.idea.flow.event.editor.processor.ConsumerSyncState
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.merge

private sealed interface EditorStreamSignal {
  data class Change(val value: com.zerostudio.idea.flow.event.editor.model.DocumentChange) : EditorStreamSignal
  data class Gap(val sequence: Long) : EditorStreamSignal
}

/** Lifecycle owner for one document collector, projection acknowledgements and stream-gap recovery. */
public class EditorStreamHandle(
  stream: DocumentChangeStream,
  registration: DocumentConsumerRegistration,
  processor: DocumentChangeProcessor,
  ownerScope: CoroutineScope,
  onRecoveryRequired: suspend (ChangeApplyResult) -> Boolean,
) : AutoCloseable {
  private class StopAfterRecovery : RuntimeException()

  private val signals: Flow<EditorStreamSignal> =
    merge(
      stream.events(registration).map(EditorStreamSignal::Change),
      stream.state
        .takeWhile { it.lifecycle != DocumentStreamLifecycle.CLOSED }
        .mapNotNull { state ->
          if (state.requiresSnapshotForAllConsumers && state.laggingSubscriberCount > 0) {
            EditorStreamSignal.Gap(state.lastCommittedSequence.value)
          } else {
            null
          }
        }
        .distinctUntilChangedBy { it.sequence },
    )

  public val job: Job = ownerScope.launch {
    try {
      signals.collect { signal ->
        when (signal) {
          is EditorStreamSignal.Change -> {
            val change = signal.value
            when (val result = processor.accept(change)) {
              is ChangeApplyResult.Applied -> stream.acknowledge(registration, change)
              is ChangeApplyResult.Duplicate -> {
                if (change.sequence == registration.cursor.sequence.next()) {
                  stream.acknowledge(registration, change)
                }
              }
              else -> recover(result, processor, registration, onRecoveryRequired)
            }
          }
          is EditorStreamSignal.Gap -> {
            val head = stream.state.value
            if (!head.requiresSnapshotForAllConsumers || head.laggingSubscriberCount == 0) {
              return@collect
            }
            val current = processor.state.value
            processor.markGapDetected(
              maxOf(head.lastCommittedRevision, current.revision),
              maxOf(head.lastCommittedSequence, current.sequence),
            )
            recover(
              ChangeApplyResult.StreamGapDetected(
                state = processor.state.value,
                committedHeadRevision = head.lastCommittedRevision,
                committedHeadSequence = head.lastCommittedSequence,
              ),
              processor,
              registration,
              onRecoveryRequired,
            )
          }
        }
      }
    } catch (_: StopAfterRecovery) {
      // The caller owns the next replay/snapshot recovery and will create a new handle.
    }
  }

  override fun close() {
    job.cancel()
  }

  private suspend fun recover(
    result: ChangeApplyResult,
    processor: DocumentChangeProcessor,
    registration: DocumentConsumerRegistration,
    onRecoveryRequired: suspend (ChangeApplyResult) -> Boolean,
  ) {
    if (!onRecoveryRequired(result)) throw StopAfterRecovery()
    val state = processor.state.value
    check(
      state.syncState == ConsumerSyncState.SYNCHRONIZED &&
        registration.cursor.revision == state.revision &&
        registration.cursor.sequence == state.sequence,
    ) {
      "Recovery callback must restore the processor and stream registration before resuming"
    }
  }
}
