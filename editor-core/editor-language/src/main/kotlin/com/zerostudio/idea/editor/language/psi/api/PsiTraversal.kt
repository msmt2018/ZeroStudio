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

/**
 * Iterative traversal whose retained frontier and per-node child buffer are bounded by
 * [PsiTraversalOptions.maxElements]. It never materializes an unbounded child sequence.
 *
 * Child order is preserved for pre-order and post-order traversal. Breadth-first traversal
 * retains at most maxElements pending entries; exceeding that budget terminates explicitly.
 */
fun PsiElement.walk(
  options: PsiTraversalOptions = PsiTraversalOptions(),
  visitor: (element: PsiElement, depth: Int) -> Boolean,
): PsiTraversalResult {
  data class Entry(val element: PsiElement, val depth: Int, val expanded: Boolean = false)

  fun readChildren(element: PsiElement): List<PsiElement>? {
    val result = ArrayList<PsiElement>()
    val iterator = element.children().iterator()
    while (iterator.hasNext()) {
      if (result.size >= options.maxElements) return null
      result.add(iterator.next())
    }
    return result
  }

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
      val children = readChildren(current.element)
        ?: return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      if (children.isNotEmpty() && current.depth >= options.maxDepth) {
        return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      }
      if (pending.size + children.size + 1 > options.maxElements) {
        return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      }
      pending.addLast(current.copy(expanded = true))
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
      val children = readChildren(current.element)
        ?: return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      if (children.isNotEmpty() && current.depth >= options.maxDepth) {
        return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = true)
      }
      if (pending.size + children.size > options.maxElements - visited) {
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
