package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import java.util.ArrayDeque
import java.util.Collections

/**
 * Canonicalizes provider fold ranges into a deterministic, strictly nested hierarchy.
 *
 * Ranges use canonical UTF-8 byte offsets and half-open containment. Nested and disjoint ranges
 * are supported; crossing ranges, duplicate IDs and duplicate ranges fail closed. Provider-supplied
 * parent IDs are validated by FoldingSnapshot before this component is called. The normalized
 * parent is always the nearest geometric ancestor, which gives the layout and gutter one
 * unambiguous hierarchy even when a provider points at a more distant ancestor.
 */
class FoldingRegionNormalizer(
  private val maxRegions: Int = DEFAULT_MAX_REGIONS,
) {
  init {
    require(maxRegions > 0)
  }

  fun normalize(regions: List<FoldRegion>): List<FoldRegion> {
    require(regions.size <= maxRegions) {
      "Folding region count exceeds the configured budget: ${regions.size} > $maxRegions"
    }
    if (regions.isEmpty()) return emptyList()

    val ids = HashSet<String>(regions.size)
    val ranges = HashSet<RangeKey>(regions.size)
    regions.forEach { region ->
      require(ids.add(region.id)) { "Duplicate folding region ID '${region.id}'" }
      require(ranges.add(RangeKey(region.range.start.byteOffset, region.range.end.byteOffset))) {
        "Duplicate folding range for region '${region.id}'"
      }
    }

    val regionsById = regions.associateBy(FoldRegion::id)
    regions.forEach { region ->
      val explicitParentId = region.parentId ?: return@forEach
      val explicitParent = regionsById[explicitParentId]
        ?: throw IllegalArgumentException(
          "Unknown folding parent '" + explicitParentId + "' for '" + region.id + "'",
        )
      require(
        explicitParent.range.start.byteOffset <= region.range.start.byteOffset &&
          region.range.end.byteOffset <= explicitParent.range.end.byteOffset &&
          explicitParent.range != region.range
      ) {
        "Folding parent '" + explicitParentId + "' must strictly contain '" + region.id + "'"
      }
    }

    val ordered = regions.sortedWith(
      compareBy<FoldRegion> { it.range.start.byteOffset }
        .thenByDescending { it.range.end.byteOffset }
        .thenBy { it.id },
    )
    val ancestors = ArrayDeque<FoldRegion>()
    val normalized = ArrayList<FoldRegion>(ordered.size)

    ordered.forEach { region ->
      val start = region.range.start.byteOffset
      val end = region.range.end.byteOffset
      while (ancestors.isNotEmpty() && start >= ancestors.last().range.end.byteOffset) {
        ancestors.removeLast()
      }
      val parent = ancestors.lastOrNull()
      if (parent != null) {
        require(end <= parent.range.end.byteOffset) {
          "Crossing folding ranges are not supported: '${parent.id}' and '${region.id}'"
        }
      }
      normalized += region.copy(parentId = parent?.id)
      ancestors.addLast(region)
    }
    return Collections.unmodifiableList(normalized)
  }

  private data class RangeKey(val start: Long, val end: Long)

  companion object {
    const val DEFAULT_MAX_REGIONS = 65_536
  }
}
