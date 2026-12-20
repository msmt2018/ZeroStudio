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
 * Iterative traversal over paged child sequences.
 *
 * Depth-first orders retain one child iterator per active ancestor. Breadth-first order retains
 * no more than the remaining visit budget. Reaching maxDepth prunes that node's descendants but
 * does not prevent traversal of permitted siblings.
 */
fun PsiElement.walk(
  options: PsiTraversalOptions = PsiTraversalOptions(),
  visitor: (element: PsiElement, depth: Int) -> Boolean,
): PsiTraversalResult {
  data class Frame(
    val element: PsiElement,
    val depth: Int,
    var children: Iterator<PsiElement>,
  )

  var visited = 0
  var limitReached = false

  fun visit(element: PsiElement, depth: Int): Boolean {
    if (visited >= options.maxElements) {
      limitReached = true
      return false
    }
    visited++
    return visitor(element, depth)
  }

  when (options.order) {
    TraversalOrder.PRE_ORDER -> {
      val stack = ArrayDeque<Frame>()
      if (!visit(this, 0)) {
        return PsiTraversalResult(visited, stoppedByVisitor = true, limitReached = false)
      }
      val rootChildren = children().iterator()
      if (rootChildren.hasNext() && options.maxDepth == 0) {
        limitReached = true
      } else {
        stack.addLast(Frame(this, 0, rootChildren))
      }

      while (stack.isNotEmpty()) {
        val frame = stack.peekLast()
        if (!frame.children.hasNext()) {
          stack.removeLast()
          continue
        }
        if (visited >= options.maxElements) {
          limitReached = true
          break
        }
        val child = frame.children.next()
        val childDepth = frame.depth + 1
        if (!visit(child, childDepth)) {
          return PsiTraversalResult(visited, stoppedByVisitor = true, limitReached = false)
        }
        val childIterator = child.children().iterator()
        if (childDepth >= options.maxDepth) {
          if (childIterator.hasNext()) limitReached = true
        } else if (childIterator.hasNext()) {
          stack.addLast(Frame(child, childDepth, childIterator))
        }
      }
    }

    TraversalOrder.POST_ORDER -> {
      val stack = ArrayDeque<Frame>()
      fun frame(element: PsiElement, depth: Int): Frame {
        val iterator = element.children().iterator()
        if (depth >= options.maxDepth && iterator.hasNext()) {
          limitReached = true
          return Frame(element, depth, emptyList<PsiElement>().iterator())
        }
        return Frame(element, depth, iterator)
      }
      stack.addLast(frame(this, 0))
      while (stack.isNotEmpty()) {
        val current = stack.peekLast()
        if (current.children.hasNext()) {
          if (visited + stack.size >= options.maxElements) {
            limitReached = true
            current.children = emptyList<PsiElement>().iterator()
            continue
          }
          val child = current.children.next()
          stack.addLast(frame(child, current.depth + 1))
          continue
        }
        stack.removeLast()
        if (!visit(current.element, current.depth)) {
          return PsiTraversalResult(visited, stoppedByVisitor = true, limitReached = false)
        }
      }
    }

    TraversalOrder.BREADTH_FIRST -> {
      val queue = ArrayDeque<Pair<PsiElement, Int>>()
      queue.addLast(this to 0)
      while (queue.isNotEmpty()) {
        val (element, depth) = queue.removeFirst()
        if (!visit(element, depth)) {
          return PsiTraversalResult(visited, stoppedByVisitor = true, limitReached = false)
        }
        val children = element.children().iterator()
        if (depth >= options.maxDepth) {
          if (children.hasNext()) limitReached = true
          continue
        }
        while (children.hasNext()) {
          if (visited + queue.size >= options.maxElements) {
            limitReached = true
            break
          }
          queue.addLast(children.next() to depth + 1)
        }
      }
    }
  }

  return PsiTraversalResult(visited, stoppedByVisitor = false, limitReached = limitReached)
}

/** Returns the deepest element whose half-open byte range contains the offset. */
fun PsiElement.findDeepestElementAt(byteOffset: Long): PsiElement? = findElementAt(byteOffset)
