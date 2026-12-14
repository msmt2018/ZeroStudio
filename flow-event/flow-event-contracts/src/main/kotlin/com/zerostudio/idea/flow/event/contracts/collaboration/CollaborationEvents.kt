package com.zerostudio.idea.flow.event.contracts.collaboration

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

public object CollaborationTopics {
  public val events: EventTopic<CollaborationEvent> =
    EventTopic.of<CollaborationEvent>("zerostudio.collaboration.events")
}

public enum class RemoteSessionStatus { CONNECTED, DISCONNECTED, RECONNECTED, FAILED }

public data class RemoteSessionChanged(
  public val sessionId: SessionId,
  public val status: RemoteSessionStatus,
  public val failureCode: FailureCode? = null,
) : CollaborationEvent {
  init {
    require((status == RemoteSessionStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed remote sessions"
    }
  }
}

public data class CollaborationMembershipChanged(
  public val sessionId: SessionId,
  public val actorId: ActorId,
  public val joined: Boolean,
) : CollaborationEvent

public enum class Presence { ACTIVE, IDLE, AWAY }

public data class PresenceChanged(
  public val sessionId: SessionId,
  public val actorId: ActorId,
  public val presence: Presence,
  public val revision: EventVersion,
) : CollaborationEvent

public enum class SyncStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED, CONFLICT }

public data class SynchronizationChanged(
  public val sessionId: SessionId,
  public val operationId: OperationId,
  public val status: SyncStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
  public val conflictId: ConflictId? = null,
) : CollaborationEvent {
  init {
    require((status == SyncStatus.PROGRESS) == (progress != null)) {
      "Progress data is required only for sync progress"
    }
    require((status == SyncStatus.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed sync"
    }
    require((status == SyncStatus.CONFLICT) == (conflictId != null)) {
      "conflictId is required only for sync conflicts"
    }
  }
}

public data class RemoteDocumentRevisionChanged(
  public val sessionId: SessionId,
  public val documentId: DocumentId,
  public val revision: EventVersion,
) : CollaborationEvent

public enum class ConflictResolution { ACCEPT_LOCAL, ACCEPT_REMOTE, MERGED }

public data class ConflictResolved(
  public val sessionId: SessionId,
  public val conflictId: ConflictId,
  public val resolution: ConflictResolution,
  public val resultingRevision: EventVersion,
) : CollaborationEvent
