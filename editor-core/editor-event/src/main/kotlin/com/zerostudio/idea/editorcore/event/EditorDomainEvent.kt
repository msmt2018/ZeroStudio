package com.zerostudio.idea.editorcore.event

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextRange

/**
 * Immutable editor-domain facts published after their owning state transition has committed.
 *
 * Events are intentionally small: they identify affected state and ranges but do not retain
 * document snapshots, text payloads, UI objects, or provider implementations.
 */
sealed interface EditorDomainEvent {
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
    init {
      require(selectionCount > 0)
    }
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

/** Envelope with monotonic in-hub sequence identity and publication time. */
data class EditorEventEnvelope(
  val sequence: Long,
  val publishedAtEpochMillis: Long,
  val event: EditorDomainEvent,
) {
  init {
    require(sequence > 0L)
    require(publishedAtEpochMillis >= 0L)
  }
}
