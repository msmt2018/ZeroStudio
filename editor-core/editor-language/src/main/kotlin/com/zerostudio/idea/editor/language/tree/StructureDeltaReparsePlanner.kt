package com.zerostudio.idea.editor.language.tree

import com.zerostudio.idea.editor.language.core.StructureDelta

/**
 * Conservative reparse-region planner for one exact prior frontend/tree snapshot.
 *
 * It only identifies the smallest existing nodes that contain edits or were explicitly
 * invalidated. It does not mutate ranges, manufacture replacement nodes, or claim that a parser
 * can safely reparse a region; the frontend remains responsible for producing replacement output.
 */
class StructureDeltaReparsePlanner {
  fun plan(
    snapshot: LanguageFrontendTreeSnapshot,
    delta: StructureDelta,
  ): TreeReparsePlan {
    val identity = snapshot.identity
    val tree = snapshot.tree
    if (!delta.canApplyTo(identity)) {
      return full(tree.rootId, "Structure delta does not apply to the exact prior snapshot")
    }
    if (tree.languageId != delta.current.languageId ||
      tree.revision != delta.current.frontendRevision
    ) {
      return full(tree.rootId, "Tree language or frontend revision changed")
    }

    val candidates = LinkedHashSet<SyntaxNodeId>()
    delta.invalidatedElementIds.forEach { elementId ->
      val id = SyntaxNodeId(elementId.value)
      if (tree.find(id) == null) {
        return full(tree.rootId, "An invalidated element is absent from the prior tree")
      }
      candidates += id
    }

    delta.edits.forEach { edit ->
      val containing = tree.smallestContaining(
        SyntaxByteRange(
          start = edit.oldRange.start.byteOffset,
          endExclusive = edit.oldRange.end.byteOffset,
        ),
      ) ?: return full(tree.rootId, "An edit is outside the prior syntax tree")
      candidates += containing.id
    }

    if (candidates.isEmpty()) {
      return TreeReparsePlan(
        requiresFullReparse = false,
        regions = emptyList(),
        reason = "No edits or invalidated elements were supplied",
      )
    }

    val collapsed = candidates.filter { candidate ->
      candidates.none { other ->
        other != candidate && tree.ancestors(candidate, tree.size).any { it.id == other }
      }
    }.sortedBy { it.value }

    return TreeReparsePlan(
      requiresFullReparse = false,
      regions = collapsed,
      reason = "Smallest containing nodes and explicit invalidations were selected conservatively",
    )
  }

  private fun full(rootId: SyntaxNodeId, reason: String) = TreeReparsePlan(
    requiresFullReparse = true,
    regions = listOf(rootId),
    reason = reason,
  )
}

/** Parser-independent result; consumers must still ask the frontend to reparse these regions. */
data class TreeReparsePlan(
  val requiresFullReparse: Boolean,
  val regions: List<SyntaxNodeId>,
  val reason: String,
) {
  init {
    require(reason.isNotBlank())
    require(regions.distinct().size == regions.size)
    require(!requiresFullReparse || regions.size == 1)
  }
}
