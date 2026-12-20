package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.TraversalOrder

/** Recursive-visitor equivalent implemented iteratively to avoid JVM stack growth. */
open class PsiRecursiveElementVisitor : PsiElementVisitor() {
  private var active = false

  override fun visitElement(element: PsiElement) {
    check(!active) { "Recursive visitor cannot be re-entered" }
    active = true
    try {
      element.walk(
        PsiTraversalOptions(
          order = TraversalOrder.PRE_ORDER,
          maxElements = maxElements,
          maxDepth = maxDepth,
        ),
      ) { current, _ ->
        if (current !== element) visitChild(current)
        true
      }
    } finally {
      active = false
    }
  }

  protected open val maxElements: Int = 100_000
  protected open val maxDepth: Int = 512

  protected open fun visitChild(element: PsiElement) {
    element.accept(object : PsiElementVisitor() {
      override fun visitElement(element: PsiElement) {
        dispatchElement(element)
      }
      override fun visitFile(file: PsiFile) {
        dispatchElement(file)
      }
      override fun visitNamedElement(element: PsiNamedElement) {
        dispatchElement(element)
      }
      override fun visitReferenceElement(element: PsiReferenceElement) {
        dispatchElement(element)
      }
    })
  }

  protected open fun dispatchElement(element: PsiElement) = Unit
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
