package com.zerostudio.idea.flow.event.contracts.collaboration

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.ActorId
import com.zerostudio.idea.flow.event.contracts.common.ConflictId
import com.zerostudio.idea.flow.event.contracts.common.DocumentId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.SessionId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Remote collaboration facts expose revisions and identities, not CRDT/OT implementation data. */
public sealed interface CollaborationEvent : Event

/**
 * Stable typed topic definitions for the Collaboration contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object CollaborationTopics {
  public val events: EventTopic<CollaborationEvent> =
    EventTopic.of<CollaborationEvent>("zerostudio.collaboration.events", schemaVersion = ContractSchemaVersions.COLLABORATION)
}

/**
 * Reported lifecycle or progress states in the Collaboration domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class RemoteSessionStatus { CONNECTED, DISCONNECTED, RECONNECTED, FAILED }

/**
 * RemoteSessionChanged is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class RemoteSessionChanged(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  public val status: RemoteSessionStatus,
  public val failureCode: FailureCode? = null,
) : CollaborationEvent {
  init {
    require(status == RemoteSessionStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed remote sessions"
    }
  }
}

/**
 * CollaborationMembershipChanged is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class CollaborationMembershipChanged(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  /** Opaque collaborator identity; profile data and personal information are not embedded.
   */
  public val actorId: ActorId,
  public val joined: Boolean,
) : CollaborationEvent

/**
 * Finite classification values used by domain event payloads in the Collaboration domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class Presence { ACTIVE, IDLE, AWAY }

/**
 * PresenceChanged is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class PresenceChanged(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  /** Opaque collaborator identity; profile data and personal information are not embedded.
   */
  public val actorId: ActorId,
  public val presence: Presence,
  /** Revision of this actor's presence state within the collaboration session.
   */
  public val revision: EventVersion,
) : CollaborationEvent

/**
 * Reported lifecycle or progress states in the Collaboration domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class SyncStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED, CONFLICT }

/**
 * SynchronizationChanged is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class SynchronizationChanged(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  public val operationId: OperationId,
  public val status: SyncStatus,
  /** Aggregate progress counters only; operation payloads and remote document content are excluded. */
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
  /** Opaque reference to a conflict record; conflicting document content is not embedded.
   */
  public val conflictId: ConflictId? = null,
) : CollaborationEvent {
  init {
    require(status == SyncStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for sync progress"
    }
    require(status == SyncStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed sync"
    }
    require(status == SyncStatus.CONFLICT == (conflictId != null)) {
      "conflictId is required only for sync conflicts"
    }
  }
}

/**
 * RemoteDocumentRevisionChanged is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class RemoteDocumentRevisionChanged(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  /** Identity of the remote document whose authoritative revision changed.
   */
  public val documentId: DocumentId,
  /** Revision of this actor's presence state within the collaboration session.
   */
  public val revision: EventVersion,
) : CollaborationEvent

/**
 * Finite classification values used by domain event payloads in the Collaboration domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class ConflictResolution { ACCEPT_LOCAL, ACCEPT_REMOTE, MERGED }

/**
 * ConflictResolved is a Collaboration-domain contract describing an authoritative cross-module fact.
 * The owning Collaboration producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. session, membership, presence, synchronization, remote revision and conflict-resolution facts; CRDT/OT content remains in dedicated synchronization channels.
 */
public data class ConflictResolved(
  /** Identity of the collaboration session that owns this membership, presence or sync event.
   */
  public val sessionId: SessionId,
  /** Opaque reference to a conflict record; conflicting document content is not embedded.
   */
  public val conflictId: ConflictId,
  public val resolution: ConflictResolution,
  /** Authoritative document revision after conflict resolution, not an event-delivery sequence.
   */
  public val resultingRevision: EventVersion,
) : CollaborationEvent
