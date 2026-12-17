package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.document.EditorDocument
import com.zerostudio.idea.flow.event.contracts.common.DocumentId as FlowDocumentId
import com.zerostudio.idea.flow.event.editor.identity.DocumentRevision
import com.zerostudio.idea.flow.event.editor.identity.DocumentSequence
import com.zerostudio.idea.flow.event.editor.identity.StreamGeneration
import com.zerostudio.idea.flow.event.editor.model.DocumentSnapshotDescriptor
import com.zerostudio.idea.flow.event.editor.recovery.DocumentResyncRequest
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotLease
import com.zerostudio.idea.flow.event.editor.recovery.DocumentSnapshotProvider
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Acquires version-bound snapshots from the authoritative EditorDocument owner.
 *
 * The producer bridge maps each committed document version V to both DocumentRevision(V) and
 * DocumentSequence(V). This provider uses that same mapping; it never guesses a sequence from an
 * unrelated revision counter or reads the mutable document after acquiring the snapshot.
 */
public class EditorDocumentSnapshotProvider(
  private val document: EditorDocument,
  private val streamGeneration: StreamGeneration,
) : DocumentSnapshotProvider {
  private val active = AtomicBoolean(true)

  override suspend fun acquire(request: DocumentResyncRequest): DocumentSnapshotLease? {
    if (!active.get()) return null
    if (request.documentId.value != document.id.value) return null
    if (request.streamGeneration != streamGeneration) return null

    val snapshot = document.snapshot()
    if (!active.get()) {
      snapshot.close()
      return null
    }

    return try {
      val revision = DocumentRevision(snapshot.version.value)
      val sequence = DocumentSequence(snapshot.version.value)
      if (
        snapshot.documentId.value != request.documentId.value ||
        revision < request.minimumRequiredRevision ||
        sequence < request.minimumRequiredSequence
      ) {
        snapshot.close()
        null
      } else {
        val descriptor = DocumentSnapshotDescriptor(
          documentId = FlowDocumentId(snapshot.documentId.value),
          streamGeneration = streamGeneration,
          revision = revision,
          sequence = sequence,
          byteLength = snapshot.byteLength,
          lineCount = snapshot.lineCount,
        )
        EditorDocumentSnapshotLease(snapshot, descriptor)
      }
    } catch (failure: Throwable) {
      snapshot.close()
      throw failure
    }
  }

  /** Retires this provider when its producer generation is stopped or replaced. */
  internal fun retire() {
    active.set(false)
  }
}
