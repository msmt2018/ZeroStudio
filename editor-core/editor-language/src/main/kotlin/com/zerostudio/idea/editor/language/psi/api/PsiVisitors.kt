package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.TraversalOrder

/**
 * Recursive-visitor equivalent implemented iteratively to avoid JVM stack growth.
 *
 * The root uses the normal visitor entry point. Descendants are dispatched directly to typed
 * callbacks, without recursively invoking accept() or starting another traversal.
 */
open class PsiRecursiveElementVisitor : PsiElementVisitor() {
  private var active = false

  override fun visitElement(element: PsiElement) {
    if (active) {
      visitGenericElement(element)
      return
    }
    active = true
    try {
      visitGenericElement(element)
      element.walk(
        PsiTraversalOptions(
          order = TraversalOrder.PRE_ORDER,
          maxElements = maxElements,
          maxDepth = maxDepth,
        ),
      ) { current, depth ->
        if (depth > 0) dispatchDescendant(current)
        true
      }
    } finally {
      active = false
    }
  }

  protected open val maxElements: Int = 100_000
  protected open val maxDepth: Int = 512

  protected open fun visitGenericElement(element: PsiElement) = Unit

  protected open fun dispatchDescendant(element: PsiElement) {
    when (element) {
      is PsiFile -> visitFile(element)
      is PsiNamedElement -> visitNamedElement(element)
      is PsiReferenceElement -> visitReferenceElement(element)
      else -> visitGenericElement(element)
    }
  }
}

/** Stateful bounded walker with explicit continuation and visitor-stop semantics. */
class PsiWalkingState(
  private val options: PsiTraversalOptions = PsiTraversalOptions(),
) {
  private var running = false

  fun walk(
    root: PsiElement,
    visitor: (PsiElement, Int) -> Boolean,
  ): PsiTraversalResult {
    check(!running) { "PsiWalkingState does not support concurrent or re-entrant walks" }
    running = true
    return try {
      root.walk(options, visitor)
    } finally {
      running = false
    }
  }
}
