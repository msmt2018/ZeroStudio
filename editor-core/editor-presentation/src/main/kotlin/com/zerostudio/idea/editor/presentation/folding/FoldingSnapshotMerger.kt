package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import java.util.Collections

/**
 * One provider result plus deterministic conflict-resolution metadata.
 */
data class FoldingProviderResult(
  val providerId: String,
  val priority: Int,
  val snapshot: FoldingSnapshot,
) {
  init {
    require(providerId.isNotBlank()) { "Folding provider ID must not be blank" }
  }
}

/**
 * Merges complete, same-scope provider results into one immutable folding snapshot.
 *
 * Provider-local region IDs are namespaced before publication. Identical ranges are resolved by
 * descending provider priority and then provider ID; crossing ranges are rejected rather than
 * silently dropping a provider's structural information. All inputs must describe the same
 * document, revision and computation scope. Incomplete provider results are not promoted to a
 * merged snapshot.
 */
class FoldingSnapshotMerger(
  private val normalizer: FoldingRegionNormalizer = FoldingRegionNormalizer(),
) {
  fun merge(
    documentId: DocumentId,
    documentVersion: DocumentVersion,
    results: List<FoldingProviderResult>,
  ): FoldingSnapshot {
    require(results.size <= MAX_PROVIDERS) {
      "Folding provider count exceeds the configured budget"
    }
    require(results.map { it.providerId }.toSet().size == results.size) {
      "A folding provider may contribute only one result per merge"
    }
    if (results.isEmpty()) return FoldingSnapshot(documentId, documentVersion, emptyList())

    val totalRegionCount = results.sumOf { it.snapshot.regions.size.toLong() }
    require(totalRegionCount <= FoldingRegionNormalizer.DEFAULT_MAX_REGIONS.toLong()) {
      "Merged folding region count exceeds the configured budget"
    }

    results.forEach { result ->
      val snapshot = result.snapshot
      require(snapshot.documentId == documentId) {
        "Folding provider '${result.providerId}' returned a foreign document"
      }
      require(snapshot.documentVersion == documentVersion) {
        "Folding provider '${result.providerId}' returned a stale document version"
      }
      require(snapshot.isComplete) {
        "Incomplete folding provider result '${result.providerId}' cannot be merged"
      }
    }

    val scope = results.first().snapshot.computedRange
    require(results.all { it.snapshot.computedRange == scope }) {
      "Folding providers must use one identical computation scope"
    }

    val orderedResults = results.sortedWith(
      compareByDescending<FoldingProviderResult> { it.priority }
        .thenBy { it.providerId },
    )
    val acceptedRanges = HashSet<RangeKey>()
    val candidates = ArrayList<FoldRegion>()
    orderedResults.forEach { result ->
      val idMap = result.snapshot.regions.associate { region ->
        region.id to namespacedId(result.providerId, region.id)
      }
      result.snapshot.regions.forEach { region ->
        val key = RangeKey(region.range.start.byteOffset, region.range.end.byteOffset)
        if (acceptedRanges.add(key)) {
          candidates += region.copy(
            id = idMap.getValue(region.id),
            // Parentage is recomputed against the merged interval set. A provider's parent may
            // have been de-duplicated in favor of a higher-priority provider's same range.
            parentId = null,
          )
        }
      }
    }

    val normalized = normalizer.normalize(candidates)
    return FoldingSnapshot(
      documentId = documentId,
      documentVersion = documentVersion,
      regions = normalized,
      computedRange = scope,
      isComplete = true,
    )
  }

  private fun namespacedId(providerId: String, regionId: String): String =
    "${providerId.length}:$providerId:$regionId"

  private data class RangeKey(val start: Long, val end: Long)

  companion object {
    const val MAX_PROVIDERS = 256
  }
}
