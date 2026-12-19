package com.zerostudio.idea.flow.event.contracts.storage

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ByteQuantity
import com.zerostudio.idea.flow.event.contracts.common.SnapshotId
import com.zerostudio.idea.flow.event.contracts.common.ConflictId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.core.model.EventVersion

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
  public val capacityBytes: ByteQuantity? = null,
  /** Used bytes from the same storage observation as [capacityBytes]. */
  public val usedBytes: ByteQuantity? = null,
) : StorageEvent {
  init {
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
  public val snapshotId: SnapshotId,
  /** Revision of the corresponding cache or storage state.
   */
  public val revision: EventVersion,
) : StorageEvent

/** Lifecycle of a database-backed storage provider, without a database handle. */
public enum class DatabaseTransition { OPENED, CLOSED, FAILED }

/** Database provider lifecycle fact. */
public data class DatabaseLifecycleChanged(
  public val storageId: ResourceId,
  public val transition: DatabaseTransition,
  public val failureCode: FailureCode? = null,
) : StorageEvent {
  init {
    require((transition == DatabaseTransition.FAILED) == (failureCode != null)) {
      "A failure code is required only for failed database lifecycle transitions"
    }
  }
}

/** Storage quota boundary notification; both quantities use bytes. */
public data class StorageQuotaExceeded(
  public val storageId: ResourceId,
  public val usedBytes: ByteQuantity,
  public val limitBytes: ByteQuantity,
) : StorageEvent {
  init { require(usedBytes.bytes > limitBytes.bytes) { "usedBytes must exceed limitBytes" } }
}
