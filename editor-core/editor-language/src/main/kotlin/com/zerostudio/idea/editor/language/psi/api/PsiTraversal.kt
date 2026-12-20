package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.TraversalOrder
import java.util.ArrayDeque

data class PsiTraversalOptions(
  val order: TraversalOrder = TraversalOrder.PRE_ORDER,
  val maxElements: Int = 100_000,
  val maxDepth: Int = 512,
) {
  init {
    require(maxElements > 0)
    require(maxDepth > 0)
  }
}

data class PsiTraversalResult(
  val visitedCount: Int,
  val stoppedByVisitor: Boolean,
  val limitReached: Boolean,
)

/** Iterative bounded traversal; deeply nested syntax does not consume the JVM call stack. */
fun PsiElement.walk(
  options: PsiTraversalOptions = PsiTraversalOptions(),
  visitor: (element: PsiElement, depth: Int) -> Boolean,
): PsiTraversalResult {
  data class Entry(val element: PsiElement, val depth: Int)
  val pending = ArrayDeque<Entry>()
  val postOrder = ArrayDeque<Entry>()
  pending.addLast(Entry(this, 0))
  var visited = 0

  while (pending.isNotEmpty()) {
    val current = pending.removeLast()
    if (current.depth > options.maxDepth) {
      return PsiTraversalResult(visited, false, true)
    }
    if (options.order == TraversalOrder.POST_ORDER) {
      postOrder.addLast(current)
    } else {
      if (visited >= options.maxElements) return PsiTraversalResult(visited, false, true)
      visited++
      if (!visitor(current.element, current.depth)) return PsiTraversalResult(visited, true, false)
    }
    val children = current.element.children().toList()
    for (index in children.indices.reversed()) {
      pending.addLast(Entry(children[index], current.depth + 1))
    }
  }

  if (options.order == TraversalOrder.POST_ORDER) {
    while (postOrder.isNotEmpty()) {
      if (visited >= options.maxElements) return PsiTraversalResult(visited, false, true)
      val current = postOrder.removeLast()
      visited++
      if (!visitor(current.element, current.depth)) return PsiTraversalResult(visited, true, false)
    }
  }
  return PsiTraversalResult(visited, false, false)
}

/** Returns the deepest element whose half-open byte range contains the offset. */
fun PsiElement.findDeepestElementAt(byteOffset: Long): PsiElement? = findElementAt(byteOffset)
