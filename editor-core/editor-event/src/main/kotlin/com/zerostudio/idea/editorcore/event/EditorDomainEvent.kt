package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.flow.event.core.api.Event

/**
 * Immutable editor-domain facts published after their owning state transition has committed.
 *
 * Flow Event owns event identity, schema validation, scope partitioning, sequence assignment and
 * subscriber lifecycle. Editor events identify affected state and ranges; they never retain
 * snapshots, text buffers, Android UI objects or provider implementations.
 */
sealed interface EditorDomainEvent : Event {
  val documentId: DocumentId?
  val documentVersion: DocumentVersion?

  data class DocumentChanged(
    override val documentId: DocumentId,
    override val documentVersion: DocumentVersion,
    val changedRanges: List<TextRange>,
    val isFullReplacement: Boolean = false,
  ) : EditorDomainEvent {
    init {
      require(changedRanges.isNotEmpty() || isFullReplacement) {
        "A document change must contain ranges or identify a full replacement"
      }
    }
  }

  data class SelectionChanged(
    override val documentId: DocumentId,
    override val documentVersion: DocumentVersion,
    val selectionCount: Int,
    val primaryRange: TextRange,
  ) : EditorDomainEvent {
    init { require(selectionCount > 0) }
  }

  data class ViewportChanged(
    override val documentId: DocumentId,
    override val documentVersion: DocumentVersion,
    val firstVisibleVisualLine: Long,
    val lastVisibleVisualLine: Long,
  ) : EditorDomainEvent {
    init {
      require(firstVisibleVisualLine >= 0L)
      require(lastVisibleVisualLine >= firstVisibleVisualLine)
    }
  }

  data class SessionLifecycle(
    override val documentId: DocumentId?,
    override val documentVersion: DocumentVersion?,
    val transition: Transition,
  ) : EditorDomainEvent {
    enum class Transition { CREATED, CLOSED, LANGUAGE_ATTACHED, LANGUAGE_DETACHED }
  }

  data class IndexingProgress(
    override val documentId: DocumentId?,
    override val documentVersion: DocumentVersion?,
    val completedUnits: Long,
    val totalUnits: Long?,
  ) : EditorDomainEvent {
    init {
      require(completedUnits >= 0L)
      require(totalUnits == null || totalUnits >= completedUnits)
    }
  }
}
