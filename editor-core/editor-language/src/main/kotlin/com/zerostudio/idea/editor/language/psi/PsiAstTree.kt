package com.zerostudio.idea.editor.language.psi

import java.util.IdentityHashMap

/**
 * Immutable index over one bounded AST. Parent links are indexed once, avoiding repeated whole-tree
 * scans during PSI navigation. Source text remains a single bounded window shared by all nodes.
 */
class PsiAstTree(
  val root: PsiAstNode,
  val sourceWindow: CharSequence,
) {
  private val parents = IdentityHashMap<PsiAstNode, PsiAstNode>()

  init {
    require(root.range.endOffset <= sourceWindow.length) {
      "AST root exceeds its source window"
    }
    val stack = ArrayDeque<PsiAstNode>()
    stack.add(root)
    while (stack.isNotEmpty()) {
      val parent = stack.removeLast()
      parent.children.forEach { child ->
        require(child.range.endOffset <= sourceWindow.length) {
          "AST child exceeds its source window"
        }
        require(parents.put(child, parent) == null) {
          "AST node instance cannot be shared by multiple parents"
        }
        stack.add(child)
      }
    }
  }

  fun findDeepestNodeAt(offset: Int): PsiAstNode? {
    if (offset < 0 || offset >= sourceWindow.length || !root.range.contains(offset)) return null
    var current = root
    while (current.children.isNotEmpty()) {
      val child = findChildAt(current.children, offset) ?: return current
      current = child
    }
    return current
  }

  fun findNodeAt(offset: Int, elementType: PsiElementType): PsiAstNode? {
    var current = findDeepestNodeAt(offset) ?: return null
    while (true) {
      if (current.elementType == elementType) return current
      current = parents[current] ?: return null
    }
  }

  fun findParentOf(target: PsiAstNode): PsiAstNode? = parents[target]

  fun textOf(node: PsiAstNode): CharSequence {
    require(node.range.endOffset <= sourceWindow.length)
    return sourceWindow.subSequence(node.range.startOffset, node.range.endOffset)
  }

  fun visit(visitor: (PsiAstNode) -> Unit) {
    val stack = ArrayDeque<PsiAstNode>()
    stack.add(root)
    while (stack.isNotEmpty()) {
      val node = stack.removeLast()
      visitor(node)
      for (index in node.children.indices.reversed()) stack.add(node.children[index])
    }
  }

  private fun findChildAt(children: List<PsiAstNode>, offset: Int): PsiAstNode? {
    var low = 0
    var high = children.lastIndex
    while (low <= high) {
      val middle = (low + high) ushr 1
      val candidate = children[middle]
      when {
        offset < candidate.range.startOffset -> high = middle - 1
        offset >= candidate.range.endOffset -> low = middle + 1
        else -> return candidate
      }
    }
    return null
  }
}
