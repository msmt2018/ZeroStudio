package com.zerostudio.idea.flow.event.contracts.git

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.BranchId
import com.zerostudio.idea.flow.event.contracts.common.StashId
import com.zerostudio.idea.flow.event.contracts.common.DiffResourceId
import com.zerostudio.idea.flow.event.contracts.common.ConflictId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.RepositoryId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot

/**
 * Reported transition labels in the Git domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class RepositoryTransition { OPENED, CLOSED, DISCOVERED }

/**
 * RepositoryLifecycleChanged is a Git-domain contract describing an authoritative cross-module fact.
 * The owning Git producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. repository, branch, operation and stash facts; remote URLs, credentials, commit bodies and command output are excluded.
 */
public data class RepositoryLifecycleChanged(
  public val repositoryId: RepositoryId,
  public val transition: RepositoryTransition,
) : GitEvent

/**
 * BranchChanged is a Git-domain contract describing an authoritative cross-module fact.
 * The owning Git producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. repository, branch, operation and stash facts; remote URLs, credentials, commit bodies and command output are excluded.
 */
public data class BranchChanged(
  public val repositoryId: RepositoryId,
  /** Stable branch identity within this repository; it is not a display label.
   */
  public val branchId: BranchId,
  /** Previous stable branch identity; absent when the branch was first selected.
   */
  public val previousBranchId: BranchId? = null,
) : GitEvent {
  init {
    require(previousBranchId == null || previousBranchId != branchId) { "A branch cannot change to itself" }
  }
}

/**
 * Category labels for the corresponding domain operation or resource in the Git domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class GitOperationKind { COMMIT, FETCH, PULL, PUSH, MERGE, REBASE, STASH }
/**
 * Reported lifecycle or progress states in the Git domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class GitOperationStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED, CONFLICT }

/**
 * GitOperationChanged is a Git-domain contract describing an authoritative cross-module fact.
 * The owning Git producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. repository, branch, operation and stash facts; remote URLs, credentials, commit bodies and command output are excluded.
 */
public data class GitOperationChanged(
  public val repositoryId: RepositoryId,
  /** Identity of the Git operation, stable across progress and terminal events.
   */
  public val operationId: OperationId,
  public val kind: GitOperationKind,
  public val status: GitOperationStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
  /** Opaque reference to a conflict record; merge content is not embedded.
   */
  public val conflictId: ConflictId? = null,
) : GitEvent {
  init {
    require(status == GitOperationStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for Git operation progress"
    }
    require(status == GitOperationStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed Git operations"
    }
    require(status == GitOperationStatus.CONFLICT == (conflictId != null)) {
      "conflictId is required only for conflict outcomes"
    }
  }
}

/**
 * Reported transition labels in the Git domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class StashTransition { CREATED, APPLIED, DROPPED }

/**
 * StashChanged is a Git-domain contract describing an authoritative cross-module fact.
 * The owning Git producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. repository, branch, operation and stash facts; remote URLs, credentials, commit bodies and command output are excluded.
 */
public data class StashChanged(
  public val repositoryId: RepositoryId,
  /** Stable stash identity within the repository; stash contents remain external.
   */
  public val stashId: StashId,
  public val transition: StashTransition,
) : GitEvent {
  init {
  }
}

/** Aggregate repository file-status update; no paths or diff contents are included. */
public data class RepositoryFileStatusChanged(
  public val repositoryId: RepositoryId,
  public val revision: com.zerostudio.idea.flow.event.core.model.EventVersion,
  public val changedFileCount: Int,
) : GitEvent {
  init { require(changedFileCount >= 0) { "changedFileCount must be non-negative" } }
}

/** Availability of an opaque diff summary resource, not the diff text itself. */
public data class DiffSummaryAvailable(
  public val repositoryId: RepositoryId,
  public val operationId: OperationId,
  public val diffResourceId: DiffResourceId,
  public val revision: com.zerostudio.idea.flow.event.core.model.EventVersion,
) : GitEvent
