package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.processor.ChangeApplyResult
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import com.zerostudio.idea.flow.event.editor.processor.ConsumerSyncState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

/** Lifecycle owner for one document stream collector and its contiguous projection acknowledgements. */
public class EditorStreamHandle(
  stream: DocumentChangeStream,
  registration: DocumentConsumerRegistration,
  processor: DocumentChangeProcessor,
  ownerScope: CoroutineScope,
  onRecoveryRequired: suspend (ChangeApplyResult) -> Boolean,
) : AutoCloseable {
  private class StopAfterRecovery : RuntimeException()

  public val job: Job = ownerScope.launch {
    try {
      stream.events(registration).collect { change ->
        when (val result = processor.accept(change)) {
          is ChangeApplyResult.Applied -> stream.acknowledge(registration, change)
          is ChangeApplyResult.Duplicate -> {
            if (change.sequence == registration.cursor.sequence.next()) {
              stream.acknowledge(registration, change)
            }
          }
          else -> {
            val recovered = onRecoveryRequired(result)
            if (!recovered) throw StopAfterRecovery()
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
      }
    } catch (_: StopAfterRecovery) {
      // The caller owns the next replay/snapshot recovery and will create a new handle.
    }
  }

  override fun close() {
    job.cancel()
  }
}
