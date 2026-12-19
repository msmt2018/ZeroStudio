package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.features.FoldingState
import com.zerostudio.idea.editor.api.model.TextRange
import java.util.LinkedHashSet

/**
 * Reconciles user-owned collapsed IDs with a new provider snapshot.
 *
 * Full-document snapshots may remove IDs that no longer exist. A same-version range snapshot may
 * remove only old regions intersecting the refreshed computation range. A range snapshot for a
 * newer document version cannot safely prune out-of-scope IDs without an exact edit mapping, so
 * those IDs are retained until a full snapshot or [FoldingEditRebaser] result is available.
 *
 * Newly discovered regions honor collapsedByDefault once. Existing IDs never have an explicit
 * user expansion overwritten by a provider refresh.
 */
class FoldingStateReconciler {
  fun reconcile(
    previousSnapshot: FoldingSnapshot,
    previousState: FoldingState,
    nextSnapshot: FoldingSnapshot,
  ): FoldingState {
    require(previousSnapshot.documentId == nextSnapshot.documentId) {
      "Cannot reconcile folding state across documents"
    }
    require(previousState.documentId == previousSnapshot.documentId &&
      previousState.documentVersion == previousSnapshot.documentVersion
    ) {
      "Previous folding state must match the previous snapshot"
    }
    require(nextSnapshot.documentVersion.value >= previousSnapshot.documentVersion.value) {
      "A stale folding snapshot cannot replace newer folding state"
    }
    // Newer partial snapshots may retain collapsed IDs outside the prior provider result's
    // computed range. Those IDs are user state, not invalid references.
    val previousIds = previousSnapshot.regions.mapTo(HashSet(), FoldRegion::id)
    val nextIds = nextSnapshot.regions.mapTo(HashSet(), FoldRegion::id)
    val retained = LinkedHashSet<String>()

    when {
      nextSnapshot.isComplete && nextSnapshot.computedRange == null -> {
        previousState.collapsedRegionIds.filterTo(retained) { it in nextIds }
      }
      nextSnapshot.computedRange != null &&
        nextSnapshot.documentVersion == previousSnapshot.documentVersion -> {
        val computedRange = requireNotNull(nextSnapshot.computedRange)
        val refreshedIds = previousSnapshot.regions.asSequence()
          .filter { it.range.intersects(computedRange) }
          .mapTo(HashSet(), FoldRegion::id)
        previousState.collapsedRegionIds.filterTo(retained) { id ->
          id !in refreshedIds || id in nextIds
        }
      }
      else -> retained.addAll(previousState.collapsedRegionIds)
    }

    nextSnapshot.regions.forEach { region ->
      if (region.collapsedByDefault && region.id !in previousIds) {
        retained += region.id
      }
    }

    return FoldingState(
      documentId = nextSnapshot.documentId,
      documentVersion = nextSnapshot.documentVersion,
      collapsedRegionIds = retained,
    )
  }

  private fun TextRange.intersects(other: TextRange): Boolean =
    start.byteOffset < other.end.byteOffset && other.start.byteOffset < end.byteOffset
}
