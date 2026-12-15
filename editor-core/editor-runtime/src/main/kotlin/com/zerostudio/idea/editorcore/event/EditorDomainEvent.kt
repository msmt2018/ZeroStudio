package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.flow.event.core.api.Event
import java.util.Collections

/**
 * Immutable editor-domain facts published after their owning state transition has committed.
 *
 * Flow Event owns event identity, schema validation, scope partitioning, sequence assignment and
 * subscriber lifecycle. Editor events identify affected state and ranges; they never retain
 * snapshots, text buffers, Android UI objects or provider implementations.
 *
 * Cursor, selection and viewport are intentionally not duplicated as discrete events: the
 * version-consistent EditorSession.stateFlow is their canonical current-state stream. High-rate
 * progress/state updates require StateEventStream or another explicitly conflated contract.
 */
sealed interface EditorDomainEvent : Event {
  val documentId: DocumentId?
  val documentVersion: DocumentVersion?

  /** Published only after the authoritative document transaction has committed. */
  class DocumentChanged(
    override val documentId: DocumentId,
    override val documentVersion: DocumentVersion,
    changedRanges: List<TextRange>,
    val isFullReplacement: Boolean = false,
  ) : EditorDomainEvent {
    val changedRanges: List<TextRange> = Collections.unmodifiableList(
      changedRanges.sortedBy { it.start.byteOffset },
    )

    init {
      require(this.changedRanges.isNotEmpty() || isFullReplacement) {
        "A document change must contain ranges or identify a full replacement"
      }
      require(this.changedRanges.zipWithNext().all { (left, right) ->
        left.end.byteOffset <= right.start.byteOffset
      }) { "Changed ranges must be ordered and non-overlapping" }
    }
  }

  data class SessionLifecycle(
    override val documentId: DocumentId?,
    override val documentVersion: DocumentVersion?,
    val transition: Transition,
  ) : EditorDomainEvent {
    enum class Transition { CREATED, CLOSED, LANGUAGE_ATTACHED, LANGUAGE_DETACHED }
  }
}
