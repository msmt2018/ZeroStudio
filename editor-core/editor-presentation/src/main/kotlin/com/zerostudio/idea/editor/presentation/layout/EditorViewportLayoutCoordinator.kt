package com.zerostudio.idea.editor.presentation.layout

import com.zerostudio.idea.editor.api.document.EditResult
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationPlan
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationPlanner
import com.zerostudio.idea.editor.presentation.layout.LayoutInvalidationReason
import com.zerostudio.idea.editor.api.layout.EditorLayoutSnapshot

/**
 * Coordinates versioned viewport geometry with post-commit document changes.
 *
 * The coordinator retains one immutable visible layout snapshot, never document text. It uses
 * [LayoutInvalidationPlanner] to decide whether a committed byte-range change intersects the
 * visible layout. A change strictly after the half-open visible range may safely reuse the
 * existing geometry after rebinding that immutable snapshot to the new document version.
 *
 * Any change that affects visible geometry, an unknown/missing commit in the version chain, or
 * a viewport-constraint change invalidates the retained layout. This deliberately fails closed:
 * without a contiguous change receipt, incremental geometry reuse is not safe.
 *
 * All state transitions are synchronized. Callbacks are not made from this class; the host
 * receives a [Decision] and owns scheduling, asynchronous layout, cancellation and publication.
 */
class EditorViewportLayoutCoordinator(
  private val documentId: DocumentId,
  initialDocumentVersion: DocumentVersion? = null,
  private val planner: LayoutInvalidationPlanner = LayoutInvalidationPlanner(),
) {
  private val lock = Any()
  private var latestDocumentVersion: DocumentVersion? = initialDocumentVersion
  private var latestLayout: EditorLayoutSnapshot? = null

  /**
   * Installs the latest completed layout. Older asynchronous layouts are rejected so they
   * cannot replace geometry already prepared for a newer document version.
   */
  fun installLayout(snapshot: EditorLayoutSnapshot): Boolean = synchronized(lock) {
    val currentVersion = latestDocumentVersion
    if (currentVersion != null && snapshot.documentVersion.value < currentVersion.value) {
      return@synchronized false
    }
    val retained = latestLayout
    if (retained != null && snapshot.documentVersion.value < retained.documentVersion.value) {
      return@synchronized false
    }
    latestDocumentVersion = snapshot.documentVersion
    latestLayout = snapshot
    true
  }

  /**
   * Advances the baseline captured after listener registration.
   *
   * If the document advanced without a matching change receipt, cached geometry is discarded.
   * A delayed older baseline never regresses the coordinator.
   */
  fun advanceBaseline(version: DocumentVersion): Boolean = synchronized(lock) {
    val current = latestDocumentVersion
    if (current != null && version.value < current.value) return@synchronized false
    if (current == null || version.value > current.value) {
      latestDocumentVersion = version
      if (latestLayout?.documentVersion?.value?.let { it < version.value } == true) {
        latestLayout = null
      }
    }
    true
  }

  /**
   * Applies one authoritative post-commit change receipt.
   *
   * Returns null for duplicate/regressing notifications. If [EditResult.previousVersion]
   * does not match the last observed version (or the retained layout version), the planner
   * receives an unknown range and must invalidate the full visible layout.
   */
  fun onDocumentChanged(change: EditResult): Decision? {
    require(change.documentId == documentId) {
      "Document change identity does not match this viewport coordinator"
    }
    require(change.newVersion.value > change.previousVersion.value) {
      "A committed document change must advance the document version"
    }

    return synchronized(lock) {
      val currentVersion = latestDocumentVersion
      if (currentVersion != null && change.newVersion.value <= currentVersion.value) {
        return@synchronized null
      }

      val layout = latestLayout
      val expectedSourceVersion = currentVersion ?: layout?.documentVersion
      val contiguous = expectedSourceVersion == change.previousVersion &&
        (layout == null || layout.documentVersion == change.previousVersion)
      val ranges = if (contiguous) change.changedRanges else emptyList()
      val plan = planner.plan(
        previous = layout,
        targetVersion = change.newVersion,
        changedRanges = ranges,
      )

      latestDocumentVersion = change.newVersion
      val reusableLayout = if (plan.canReuseGeometry && layout != null) {
        layout.copy(documentVersion = change.newVersion).also { latestLayout = it }
      } else {
        latestLayout = null
        null
      }
      Decision(plan, reusableLayout)
    }
  }

  /**
   * Invalidates geometry after viewport constraints change (size, density, font metrics,
   * wrapping or other layout-affecting configuration). The target version must not regress.
   */
  fun onConstraintsChanged(targetVersion: DocumentVersion): Decision = synchronized(lock) {
    val current = latestDocumentVersion
    require(current == null || targetVersion.value >= current.value) {
      "Constraint invalidation cannot target an older document version"
    }
    val plan = planner.plan(
      previous = latestLayout,
      targetVersion = targetVersion,
      changedRanges = emptyList(),
      constraintsChanged = true,
    )
    latestDocumentVersion = targetVersion
    latestLayout = null
    Decision(plan, reusableLayout = null)
  }

  /** Clears retained geometry while preserving the document-version fence. */
  fun clearLayout() {
    synchronized(lock) {
      latestLayout = null
    }
  }

  fun snapshot(): StateSnapshot = synchronized(lock) {
    StateSnapshot(latestDocumentVersion, latestLayout)
  }

  data class Decision(
    val plan: LayoutInvalidationPlan,
    /** Non-null only when existing geometry is proven valid for the target version. */
    val reusableLayout: EditorLayoutSnapshot?,
  ) {
    init {
      require((reusableLayout != null) == plan.canReuseGeometry)
      require(reusableLayout == null || reusableLayout.documentVersion == plan.targetVersion)
    }
  }

  data class StateSnapshot(
    val documentVersion: DocumentVersion?,
    val layout: EditorLayoutSnapshot?,
  ) {
    init {
      require(layout == null || documentVersion == layout.documentVersion)
    }
  }
}
