package com.zerostudio.idea.flow.event.contracts.editor

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.EditorInstanceId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProjectId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.contracts.common.ContractRevision
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic

/** Coarse document facts; content deltas, Journal entries and revision gates belong to Editor. */
public sealed interface EditorEvent : Event

/**
 * Stable typed topic definitions for the Editor contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object EditorTopics {
  public val events: EventTopic<EditorEvent> =
    EventTopic.of<EditorEvent>("zerostudio.editor.events", schemaVersion = ContractSchemaVersions.EDITOR)
}

/**
 * Reported transition labels in the Editor domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class DocumentTransition { CREATED, OPENED, CLOSED, RENAMED, DELETED }

/**
 * Coarse editor lifecycle/state contract for DocumentLifecycleChanged. The document or editor-instance owner
 * publishes it after the corresponding authoritative transition; document deltas and content
 * remain in the Editor document/stream APIs. Runtime adapters assign the routing scope.
 */
public data class DocumentLifecycleChanged(
  /** Stable identity of the document whose lifecycle or save state changed.
   */
  public val documentId: DocumentId,
  public val projectId: ProjectId,
  public val transition: DocumentTransition,
  /** Optional committed document revision; absent when the lifecycle fact precedes a content revision. */
  public val revision: ContractRevision? = null,
) : EditorEvent

/**
 * Coarse editor lifecycle/state contract for DocumentDirtyChanged. The document or editor-instance owner
 * publishes it after the corresponding authoritative transition; document deltas and content
 * remain in the Editor document/stream APIs. Runtime adapters assign the routing scope.
 */
public data class DocumentDirtyChanged(
  /** Stable identity of the document whose lifecycle or save state changed.
   */
  public val documentId: DocumentId,
  public val revision: ContractRevision,
  public val dirty: Boolean,
) : EditorEvent

/**
 * Terminal outcomes reported by the owning operation in the Editor domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class SaveOutcome { SAVED, FAILED, CANCELLED }

/**
 * Coarse editor lifecycle/state contract for DocumentSaveCompleted. The document or editor-instance owner
 * publishes it after the corresponding authoritative transition; document deltas and content
 * remain in the Editor document/stream APIs. Runtime adapters assign the routing scope.
 */
public data class DocumentSaveCompleted(
  /** Correlation identity for the save request; it does not carry document content.
   */
  public val requestId: RequestId,
  /** Stable identity of the document whose lifecycle or save state changed.
   */
  public val documentId: DocumentId,
  public val outcome: SaveOutcome,
  public val failureCode: FailureCode? = null,
) : EditorEvent {
  init {
    require(outcome == SaveOutcome.FAILED == (failureCode != null)) {
      "A failure code is required only for failed saves"
    }
  }
}

/**
 * Reported transition labels in the Editor domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class EditorInstanceTransition { CREATED, DISPOSED, FOCUSED, BLURRED }

/**
 * Coarse editor lifecycle/state contract for EditorInstanceLifecycleChanged. The document or editor-instance owner
 * publishes it after the corresponding authoritative transition; document deltas and content
 * remain in the Editor document/stream APIs. Runtime adapters assign the routing scope.
 */
public data class EditorInstanceLifecycleChanged(
  public val editorInstanceId: EditorInstanceId,
  /** Stable identity of the document whose lifecycle or save state changed.
   */
  public val documentId: DocumentId,
  public val transition: EditorInstanceTransition,
) : EditorEvent

/** Latest document state belongs in StateFlow; it is not a replayed fact event. */
/**
 * Coarse editor lifecycle/state contract for DocumentState. The document or editor-instance owner
 * publishes it after the corresponding authoritative transition; document deltas and content
 * remain in the Editor document/stream APIs. Runtime adapters assign the routing scope.
 */
public data class DocumentState(
  /** Stable identity of the document whose lifecycle or save state changed.
   */
  public val documentId: DocumentId,
  public val revision: ContractRevision,
  public val dirty: Boolean,
  public val readOnly: Boolean,
)
