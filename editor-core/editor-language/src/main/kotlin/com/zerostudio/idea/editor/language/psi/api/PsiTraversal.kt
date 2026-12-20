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

/** Iterative bounded traversal with pre-order, post-order and breadth-first semantics. */
fun PsiElement.walk(
  options: PsiTraversalOptions = PsiTraversalOptions(),
  visitor: (element: PsiElement, depth: Int) -> Boolean,
): PsiTraversalResult {
  data class Entry(val element: PsiElement, val depth: Int, val expanded: Boolean = false)
  val pending = ArrayDeque<Entry>()
  pending.addLast(Entry(this, 0))
  var visited = 0

  while (pending.isNotEmpty()) {
    val current = if (options.order == TraversalOrder.BREADTH_FIRST) {
      pending.removeFirst()
    } else {
      pending.removeLast()
    }
    if (current.depth > options.maxDepth) {
      return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
    }

    if (options.order == TraversalOrder.POST_ORDER && !current.expanded) {
      pending.addLast(current.copy(expanded = true))
      val children = current.element.children().toList()
      if (children.isNotEmpty() && current.depth >= options.maxDepth) {
        return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      }
      for (index in children.indices.reversed()) {
        pending.addLast(Entry(children[index], current.depth + 1))
      }
      continue
    }

    if (visited >= options.maxElements) {
      return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
    }
    visited++
    if (!visitor(current.element, current.depth)) {
      return PsiTraversalResult(visited, stoppedByVisitor = true, limitReached = false)
    }

    if (options.order != TraversalOrder.POST_ORDER) {
      val children = current.element.children().toList()
      if (children.isNotEmpty() && current.depth >= options.maxDepth) {
        return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      }
      if (options.order == TraversalOrder.BREADTH_FIRST) {
        children.forEach { pending.addLast(Entry(it, current.depth + 1)) }
      } else {
        for (index in children.indices.reversed()) {
          pending.addLast(Entry(children[index], current.depth + 1))
        }
      }
    }
  }

  return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = false)
}

/** Returns the deepest element whose half-open byte range contains the offset. */
fun PsiElement.findDeepestElementAt(byteOffset: Long): PsiElement? = findElementAt(byteOffset)
