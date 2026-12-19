package com.zerostudio.idea.flow.event.contracts.search

import com.zerostudio.idea.flow.event.contracts.common.requireStableId
import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.contracts.common.ResourceId
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.SymbolId
import com.zerostudio.idea.flow.event.contracts.common.SearchId

/**
 * Reported lifecycle or progress states in the Search / Index domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class SearchStatus { STARTED, PROGRESS, COMPLETED, FAILED, CANCELLED }

/**
 * SearchLifecycleChanged is a Search-domain contract describing an authoritative cross-module fact.
 * The owning Search producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. search/index/symbol lifecycle and page availability; full result sets are represented by bounded page resources.
 */
public data class SearchLifecycleChanged(
  public val searchId: SearchId,
  public val status: SearchStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : SearchEvent {
  init {
    require(status == SearchStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for search progress"
    }
    require(status == SearchStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed searches"
    }
  }
}

/**
 * SearchResultPageAvailable is a Search-domain contract describing an authoritative cross-module fact.
 * The owning Search producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. search/index/symbol lifecycle and page availability; full result sets are represented by bounded page resources.
 */
public data class SearchResultPageAvailable(
  public val searchId: SearchId,
  /** Opaque reference to a bounded result page; result documents are not embedded.
   */
  public val page: ResourceId,
  /** Zero-based result offset within this search result set.
   */
  public val offset: Long,
  /** Number of result entries in the referenced page.
   */
  public val resultCount: Int,
  /** True when this page is the final page for the search operation.
   */
  public val terminal: Boolean,
) : SearchEvent {
  init {
    require(offset >= 0L) { "offset must be non-negative" }
    require(resultCount >= 0) { "resultCount must be non-negative" }
    require(offset <= Long.MAX_VALUE - resultCount.toLong()) { "result page range overflow" }
  }
}

/**
 * Reported lifecycle or progress states in the Search / Index domain.
 * These values describe producer-owned facts; they do not execute, authorize, or acknowledge work.
 */
public enum class IndexStatus { BUILD_STARTED, BUILD_PROGRESS, BUILD_COMPLETED, BUILD_FAILED, INVALIDATED }

/**
 * IndexLifecycleChanged is a Search-domain contract describing an authoritative cross-module fact.
 * The owning Search producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. search/index/symbol lifecycle and page availability; full result sets are represented by bounded page resources.
 */
public data class IndexLifecycleChanged(
  public val indexId: ResourceId,
  public val status: IndexStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : SearchEvent {
  init {
    require(status == IndexStatus.BUILD_PROGRESS == (progress != null)) {
      "Progress data is required only for index progress"
    }
    require(status == IndexStatus.BUILD_FAILED == (failureCode != null)) {
      "A failure code is required only for failed index builds"
    }
  }
}

/**
 * SymbolIndexChanged is a Search-domain contract describing an authoritative cross-module fact.
 * The owning Search producer emits it after the corresponding state transition; consumers
 * use its stable identifiers/revisions for coordination. search/index/symbol lifecycle and page availability; full result sets are represented by bounded page resources.
 */
public data class SymbolIndexChanged(
  public val indexId: ResourceId,
  /** Stable symbol identity; source text and symbol body are not embedded.
   */
  public val symbolId: SymbolId,
  public val removed: Boolean,
) : SearchEvent {
  init {
  }
}

/** Workspace scan lifecycle summary; scanned paths and file contents are not embedded. */
public data class WorkspaceScanChanged(
  public val workspaceId: com.zerostudio.idea.flow.event.contracts.common.WorkspaceId,
  public val operationId: OperationId,
  public val status: SearchStatus,
  public val progress: ProgressSnapshot? = null,
  public val failureCode: FailureCode? = null,
) : SearchEvent {
  init {
    require(status == SearchStatus.PROGRESS == (progress != null)) {
      "Progress data is required only for workspace scan progress"
    }
    require(status == SearchStatus.FAILED == (failureCode != null)) {
      "A failure code is required only for failed workspace scans"
    }
  }
}
