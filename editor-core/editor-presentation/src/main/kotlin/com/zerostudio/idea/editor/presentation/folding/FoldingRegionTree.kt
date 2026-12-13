package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldRegion
import com.zerostudio.idea.editor.api.features.FoldingSnapshot
import java.util.Collections

/**
 * Immutable hierarchy node. Children are ordered by ascending start offset and are disjoint.
 */
class FoldingRegionNode internal constructor(
  val region: FoldRegion,
  val parentId: String?,
  children: List<FoldingRegionNode>,
) {
  val children: List<FoldingRegionNode> = Collections.unmodifiableList(ArrayList(children))
}

/**
 * Read-only interval hierarchy for one exact folding snapshot.
 *
 * Construction is linear after normalization. Point lookup is O(depth * log(siblings)); no
 * per-frame sorting or document text access is performed. The tree stores only fold metadata and
 * never owns a document snapshot or layout object.
 */
class FoldingRegionTree private constructor(
  val documentId: com.zerostudio.idea.editor.api.model.DocumentId,
  val documentVersion: com.zerostudio.idea.editor.api.model.DocumentVersion,
  roots: List<FoldingRegionNode>,
  nodes: List<FoldingRegionNode>,
  nodesById: Map<String, FoldingRegionNode>,
) {
  val roots: List<FoldingRegionNode> = Collections.unmodifiableList(ArrayList(roots))
  val nodes: List<FoldingRegionNode> = Collections.unmodifiableList(ArrayList(nodes))
  private val nodesById: Map<String, FoldingRegionNode> =
    Collections.unmodifiableMap(LinkedHashMap(nodesById))

  fun node(regionId: String): FoldingRegionNode? = nodesById[regionId]

  /** Returns the deepest region containing [offset], or null when it is outside every region. */
  fun deepestContaining(offset: Long): FoldingRegionNode? {
    require(offset >= 0L)
    var siblings = roots
    var match: FoldingRegionNode? = null
    while (true) {
      val next = findContaining(siblings, offset) ?: return match
      match = next
      siblings = next.children
    }
  }

  /** Returns outermost-to-innermost containing regions at a canonical UTF-8 byte offset. */
  fun containingPath(offset: Long): List<FoldingRegionNode> {
    require(offset >= 0L)
    val path = ArrayList<FoldingRegionNode>()
    var siblings = roots
    while (true) {
      val next = findContaining(siblings, offset) ?: break
      path += next
      siblings = next.children
    }
    return Collections.unmodifiableList(path)
  }

  fun ancestors(regionId: String): List<FoldingRegionNode> {
    val target = nodesById[regionId] ?: return emptyList()
    val result = ArrayList<FoldingRegionNode>()
    var parentId = target.parentId
    while (parentId != null) {
      val parent = nodesById[parentId] ?: break
      result += parent
      parentId = parent.parentId
    }
    result.reverse()
    return Collections.unmodifiableList(result)
  }

  private fun findContaining(
    siblings: List<FoldingRegionNode>,
    offset: Long,
  ): FoldingRegionNode? {
    var low = 0
    var high = siblings.size
    while (low < high) {
      val middle = (low + high) ushr 1
      if (siblings[middle].region.range.start.byteOffset <= offset) low = middle + 1
      else high = middle
    }
    if (low == 0) return null
    val candidate = siblings[low - 1]
    return candidate.takeIf { offset < it.region.range.end.byteOffset }
  }

  companion object {
    fun build(
      snapshot: FoldingSnapshot,
      normalizer: FoldingRegionNormalizer = FoldingRegionNormalizer(),
    ): FoldingRegionTree {
      val normalized = normalizer.normalize(snapshot.regions)
      val mutable = ArrayList<MutableNode>(normalized.size)
      val stack = ArrayList<Int>()
      val indexById = HashMap<String, Int>(normalized.size)

      normalized.forEach { region ->
        val start = region.range.start.byteOffset
        while (stack.isNotEmpty() &&
          start >= normalized[stack.last()].range.end.byteOffset
        ) {
          stack.removeAt(stack.lastIndex)
        }
        val parentIndex = stack.lastOrNull()
        if (parentIndex != null) {
          require(region.range.end.byteOffset <= normalized[parentIndex].range.end.byteOffset) {
            "Folding snapshot contains crossing regions"
          }
        }
        val index = mutable.size
        val node = MutableNode(region, parentIndex)
        mutable += node
        if (parentIndex == null) {
          // Root indices are collected below in canonical order.
        } else {
          mutable[parentIndex].children += index
        }
        check(indexById.put(region.id, index) == null) {
          "Folding region IDs must be unique"
        }
        stack += index
      }

      // Reverse preorder guarantees every child has already been materialized. This avoids
      // recursive construction and remains safe for deeply nested generated regions.
      val built = arrayOfNulls<FoldingRegionNode>(mutable.size)
      for (index in mutable.indices.reversed()) {
        val source = mutable[index]
        val children = source.children.map { childIndex ->
          requireNotNull(built[childIndex])
        }
        built[index] = FoldingRegionNode(
          region = source.region,
          parentId = source.parentIndex?.let { mutable[it].region.id },
          children = children,
        )
      }

      val allNodes = built.map { requireNotNull(it) }
      val rootNodes = mutable.indices.filter { mutable[it].parentIndex == null }.map { allNodes[it] }
      val byId = HashMap<String, FoldingRegionNode>(allNodes.size)
      allNodes.forEach { byId[it.region.id] = it }
      return FoldingRegionTree(
        documentId = snapshot.documentId,
        documentVersion = snapshot.documentVersion,
        roots = rootNodes,
        nodes = allNodes,
        nodesById = byId,
      )
    }
  }

  private class MutableNode(
    val region: FoldRegion,
    val parentIndex: Int?,
    val children: MutableList<Int> = ArrayList(),
  )
}
