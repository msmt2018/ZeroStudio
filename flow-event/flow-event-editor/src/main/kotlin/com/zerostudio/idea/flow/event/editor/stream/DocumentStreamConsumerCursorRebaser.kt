package com.zerostudio.idea.flow.event.editor.stream

import com.zerostudio.idea.flow.event.editor.processor.ConsumerRevisionState
import com.zerostudio.idea.flow.event.editor.recovery.DocumentConsumerCursorRebaser

/** Bridges validated snapshot state into one active document-stream registration. */
public class DocumentStreamConsumerCursorRebaser(
  private val stream: DocumentChangeStream,
  private val registration: DocumentConsumerRegistration,
) : DocumentConsumerCursorRebaser {
  override suspend fun rebase(state: ConsumerRevisionState) {
    stream.rebaseConsumer(
      registration = registration,
      cursor = DocumentConsumerCursor(
        documentId = state.documentId,
        streamGeneration = state.streamGeneration,
        revision = state.revision,
        sequence = state.sequence,
        lastTransactionId = state.lastTransactionId,
      ),
    )
  }
}
