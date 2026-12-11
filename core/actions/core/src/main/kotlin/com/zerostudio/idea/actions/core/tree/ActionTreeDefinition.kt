package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import java.util.Collections

class ActionTreeDefinition(
  val id: ActionTreeId,
  children: Collection<ActionTreeNode>,
) {
  val children: List<ActionTreeNode> = Collections.unmodifiableList(children.toList())

  init {
    val seen = HashSet<ActionNodeId>()
    fun visit(nodes: List<ActionTreeNode>) {
      nodes.forEach { node ->
        require(seen.add(node.id)) { "Duplicate ActionTree node identity: " + node.id.value }
        when (node) {
          is GroupNode -> visit(node.children)
          is SubmenuNode -> visit(node.children)
          is ActionNode, is SeparatorNode, is HeaderNode -> Unit
        }
      }
    }
    visit(this.children)
  }
}
