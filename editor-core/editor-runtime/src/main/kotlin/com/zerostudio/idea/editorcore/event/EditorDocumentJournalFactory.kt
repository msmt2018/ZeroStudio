package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.journal.DocumentChangeJournal

/**
 * Supplies the journal for one producer lifetime.
 *
 * Returning null explicitly selects dispatch without a journal. Durable implementations must
 * persist generation high-water metadata and retain referenced payloads while entries are retained.
 */
public fun interface EditorDocumentJournalFactory {
  public fun create(
    documentId: DocumentId,
    streamGeneration: StreamGeneration,
    initialRevision: DocumentRevision,
    initialSequence: DocumentSequence,
  ): DocumentChangeJournal?
}
