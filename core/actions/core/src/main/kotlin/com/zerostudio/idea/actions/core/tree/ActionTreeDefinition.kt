package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import java.util.ArrayDeque
import java.util.Collections

/**
 * Immutable tree definition with bounded structural complexity and globally unique node IDs.
 *
 * The limits protect recursive resolution and rendering from malformed extension-provided trees.
 */
class ActionTreeDefinition(
  val id: ActionTreeId,
  children: Collection<ActionTreeNode>,
  val revision: Long = 0L,
) {
  val children: List<ActionTreeNode> = Collections.unmodifiableList(children.toList())

  init {
    require(revision >= 0L) { "ActionTree revision cannot be negative" }
    val seen = HashSet<ActionNodeId>()
    val pending = ArrayDeque<Pair<ActionTreeNode, Int>>()
    this.children.asReversed().forEach { pending.addLast(it to 1) }
    var visited = 0

    while (pending.isNotEmpty()) {
      val (node, depth) = pending.removeLast()
      require(depth <= MAX_DEPTH) {
        "ActionTree exceeds maximum nesting depth of " + MAX_DEPTH
      }
      visited += 1
      require(visited <= MAX_NODES) {
        "ActionTree exceeds maximum node count of " + MAX_NODES
      }
      require(seen.add(node.id)) {
        "Duplicate ActionTree node identity: " + node.id.value
      }

      val nested = when (node) {
        is GroupNode -> node.children
        is SubmenuNode -> node.children
        is ActionNode, is SeparatorNode, is HeaderNode, is DynamicGroupNode -> emptyList()
      }
      nested.asReversed().forEach { pending.addLast(it to (depth + 1)) }
    }
  }

  override fun equals(other: Any?): Boolean =
    other is ActionTreeDefinition &&
      id == other.id &&
      revision == other.revision &&
      children == other.children

  override fun hashCode(): Int = listOf(id, revision, children).hashCode()

  override fun toString(): String =
    "ActionTreeDefinition(id=" + id + ", revision=" + revision +
      ", children=" + children + ")"

  private companion object {
    const val MAX_DEPTH = 64
    const val MAX_NODES = 10_000
  }
}
