package com.zerostudio.idea.editor.language.psi

/**
 * Immutable index over one bounded AST. Nodes retain ranges and child references only; source text
 * remains owned by the parse window and is never copied into individual AST nodes.
 */
class PsiAstTree(
  val root: PsiAstNode,
  val sourceWindow: CharSequence,
) {
  init {
    require(root.range.endOffset <= sourceWindow.length) {
      "AST root exceeds its source window"
    }
  }

  fun findDeepestNodeAt(offset: Int): PsiAstNode? {
    if (offset < 0 || offset >= sourceWindow.length || !root.range.contains(offset)) return null
    var current = root
    while (true) {
      val child = current.children.firstOrNull { it.range.contains(offset) } ?: return current
      current = child
    }
  }

  fun findNodeAt(offset: Int, elementType: PsiElementType): PsiAstNode? {
    var current = findDeepestNodeAt(offset) ?: return null
    while (true) {
      if (current.elementType == elementType) return current
      current = findParentOf(current) ?: return null
    }
  }

  fun findParentOf(target: PsiAstNode): PsiAstNode? {
    if (target === root) return null
    val stack = ArrayDeque<PsiAstNode>()
    stack.add(root)
    while (stack.isNotEmpty()) {
      val node = stack.removeLast()
      if (node.children.any { it === target }) return node
      node.children.forEach(stack::add)
    }
    return null
  }

  fun textOf(node: PsiAstNode): CharSequence {
    require(node.range.endOffset <= sourceWindow.length)
    return sourceWindow.subSequence(node.range.startOffset, node.range.endOffset)
  }

  inline fun visit(visitor: (PsiAstNode) -> Unit) {
    fun walk(node: PsiAstNode) {
      visitor(node)
      node.children.forEach(::walk)
    }
    walk(root)
  }
}
