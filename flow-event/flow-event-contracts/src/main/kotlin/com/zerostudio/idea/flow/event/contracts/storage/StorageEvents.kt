package com.zerostudio.idea.flow.event.contracts.storage

import com.zerostudio.idea.flow.event.contracts.common.ContractSchemaVersions

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ConflictId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.model.EventVersion

/** Storage facts report outcomes and references, never transaction contents or database handles. */
public sealed interface StorageEvent : Event

/**
 * Stable typed topic definitions for the Storage contract family.
 * Runtime adapters assign routing scope and event metadata; declaration does not imply integration.
 */
public object StorageTopics {
  public val events: EventTopic<StorageEvent> =
    EventTopic.of<StorageEvent>("zerostudio.storage.events", schemaVersion = ContractSchemaVersions.STORAGE)
}

/**
 * Finite classification values used by domain event payloads in the Storage domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class StorageAvailability { AVAILABLE, UNAVAILABLE, FULL, PERMISSION_CHANGED }

/**
 * StorageStateChanged is a Storage-domain contract describing an authoritative cross-module fact.
 * The owning Storage producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. storage availability, operation, cache and snapshot outcome facts; transaction contents and database/platform handles are excluded.
 */
public data class StorageStateChanged(
  /** Opaque storage-volume/provider identity; it is not a filesystem path.
   */
  public val storageId: ResourceId,
  public val availability: StorageAvailability,
  /** Total storage capacity when the platform can report it. */
  public val capacityBytes: Long? = null,
  /** Used bytes from the same storage observation as [capacityBytes]. */
  public val usedBytes: Long? = null,
) : StorageEvent {
  init {
    require(capacityBytes == null || capacityBytes >= 0L) { "capacityBytes must be non-negative" }
    require(usedBytes == null || usedBytes >= 0L) { "usedBytes must be non-negative" }
    require(capacityBytes == null || usedBytes == null || usedBytes <= capacityBytes) {
      "usedBytes cannot exceed capacityBytes"
    }
  }
}

/**
 * Category labels for the corresponding domain operation or resource in the Storage domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class StorageOperationKind {
  TRANSACTION, PERSISTENCE_SAVE, MIGRATION, SNAPSHOT_CREATE, SNAPSHOT_RESTORE, SYNC,
}

/**
 * Reported lifecycle or progress states in the Storage domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class StorageOperationStatus { STARTED, COMPLETED, FAILED, CONFLICT, EXPIRED }

/**
 * StorageOperationChanged is a Storage-domain contract describing an authoritative cross-module fact.
 * The owning Storage producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. storage availability, operation, cache and snapshot outcome facts; transaction contents and database/platform handles are excluded.
 */
public data class StorageOperationChanged(
  public val operationId: OperationId,
  public val kind: StorageOperationKind,
  public val status: StorageOperationStatus,
  public val failureCode: FailureCode? = null,
  /** Opaque reference to the conflict record; conflict content remains in the storage API.
   */
  public val conflictId: ConflictId? = null,
) : StorageEvent {
  init {
    require(status == StorageOperationStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed storage operations"
    }
    require(status == StorageOperationStatus.CONFLICT == (conflictId != null)) {
      "conflictId is required only for storage conflicts"
    }
  }
}

/**
 * Reported transition labels in the Storage domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class CacheTransition { HIT, MISS, INVALIDATED, CLEARED }

/**
 * CacheChanged is a Storage-domain contract describing an authoritative cross-module fact.
 * The owning Storage producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. storage availability, operation, cache and snapshot outcome facts; transaction contents and database/platform handles are excluded.
 */
public data class CacheChanged(
  public val cacheId: ResourceId,
  public val transition: CacheTransition,
  /** Revision of the corresponding cache or storage state.
   */
  public val revision: EventVersion,
) : StorageEvent

/**
 * SnapshotRestored is a Storage-domain contract describing an authoritative cross-module fact.
 * The owning Storage producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. storage availability, operation, cache and snapshot outcome facts; transaction contents and database/platform handles are excluded.
 */
public data class SnapshotRestored(
  /** Identity of the materialized snapshot that was restored.
   */
  public val snapshotId: ResourceId,
  /** Revision of the corresponding cache or storage state.
   */
  public val revision: EventVersion,
) : StorageEvent
