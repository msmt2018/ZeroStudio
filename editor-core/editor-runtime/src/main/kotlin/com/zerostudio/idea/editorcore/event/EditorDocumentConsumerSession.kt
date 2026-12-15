package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.editor.identity.DocumentConsumerId
import com.zerostudio.idea.flow.event.editor.journal.JournalDurability
import com.zerostudio.idea.flow.event.editor.processor.DocumentChangeProcessor
import com.zerostudio.idea.flow.event.editor.stream.DocumentConsumerRegistration
import com.zerostudio.idea.flow.event.editor.stream.EditorStreamHandle
import kotlinx.coroutines.Job

/** One projection consumer attached to one producer generation. */
public class EditorDocumentConsumerSession internal constructor(
  public val consumerId: DocumentConsumerId,
  public val processor: DocumentChangeProcessor,
  public val registration: DocumentConsumerRegistration,
  private val stream: com.zerostudio.idea.flow.event.editor.stream.DocumentChangeStream,
  private val handle: EditorStreamHandle,
  public val journalDurability: JournalDurability?,
) {
  public val job: Job
    get() = handle.job

  public val isActive: Boolean
    get() = handle.job.isActive

  /** Cancels collection and waits for stream registration detachment. */
  public suspend fun closeAndJoin() {
    handle.close()
    handle.job.join()
    stream.unregisterConsumer(registration)
  }
}
