package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.TraversalOrder

/** Bounded tree queries over the neutral PSI facade. */
object PsiTreeUtil {
  fun getParentOfType(
    element: PsiElement,
    type: Class<out PsiElement>,
    strict: Boolean = false,
    maxDepth: Int = 512,
  ): PsiElement? {
    require(maxDepth > 0)
    var current = if (strict) element.parent else element
    var depth = 0
    while (current != null && depth < maxDepth) {
      if (type.isInstance(current)) return current
      current = current.parent
      depth++
    }
    return null
  }

  inline fun <reified T : PsiElement> getParentOfType(
    element: PsiElement,
    strict: Boolean = false,
    maxDepth: Int = 512,
  ): T? = getParentOfType(element, T::class.java, strict, maxDepth) as? T

  fun getChildrenOfType(
    element: PsiElement,
    type: Class<out PsiElement>,
    maxElements: Int = 100_000,
  ): List<PsiElement> {
    require(maxElements > 0)
    val result = ArrayList<PsiElement>()
    var examined = 0
    for (child in element.children()) {
      examined++
      check(examined <= maxElements) {
        "PSI child query examined more than maxElements=$maxElements children"
      }
      if (type.isInstance(child)) result += child
    }
    return result
  }

  inline fun <reified T : PsiElement> getChildrenOfType(
    element: PsiElement,
    maxElements: Int = 100_000,
  ): List<T> = getChildrenOfType(element, T::class.java, maxElements).filterIsInstance<T>()

  fun findChildOfType(
    element: PsiElement,
    type: Class<out PsiElement>,
    maxElements: Int = 100_000,
    maxDepth: Int = 512,
  ): PsiElement? {
    var found: PsiElement? = null
    element.walk(
      PsiTraversalOptions(
        order = TraversalOrder.PRE_ORDER,
        maxElements = maxElements,
        maxDepth = maxDepth,
      ),
    ) { current, depth ->
      if (depth > 0 && type.isInstance(current)) {
        found = current
        false
      } else true
    }
    return found
  }

  inline fun <reified T : PsiElement> findChildOfType(
    element: PsiElement,
    maxElements: Int = 100_000,
    maxDepth: Int = 512,
  ): T? = findChildOfType(element, T::class.java, maxElements, maxDepth) as? T

  fun getDeepestFirst(element: PsiElement): PsiElement {
    var current = element
    while (true) current = current.firstChild() ?: return current
  }

  fun getDeepestLast(element: PsiElement): PsiElement {
    var current = element
    while (true) current = current.lastChild() ?: return current
  }

  fun findCommonParent(first: PsiElement, second: PsiElement, maxDepth: Int = 512): PsiElement? {
    require(maxDepth > 0)
    val firstIdentity = (first as? SnapshotPsiElement)?.snapshotIdentity
      ?: (first as? PsiFile)?.identity
    val secondIdentity = (second as? SnapshotPsiElement)?.snapshotIdentity
      ?: (second as? PsiFile)?.identity
    if (firstIdentity != secondIdentity) return null
    if (firstIdentity == null) {
      fun rootOf(element: PsiElement): PsiElement {
        var root = element
        var remaining = maxDepth
        while (remaining-- > 0) {
          val parent = root.parent ?: return root
          root = parent
        }
        return root
      }
      if (rootOf(first) !== rootOf(second)) return null
    }
    val ancestors = HashSet<com.zerostudio.idea.editor.language.api.ElementId>()
    var current: PsiElement? = first
    var depth = 0
    while (current != null && depth++ < maxDepth) {
      ancestors += current.id
      current = current.parent
    }
    current = second
    depth = 0
    while (current != null && depth++ < maxDepth) {
      if (current.id in ancestors) return current
      current = current.parent
    }
    return null
  }

  fun collectElements(
    root: PsiElement,
    maxElements: Int = 100_000,
    maxDepth: Int = 512,
    predicate: (PsiElement) -> Boolean,
  ): List<PsiElement> {
    val result = ArrayList<PsiElement>()
    root.walk(PsiTraversalOptions(maxElements = maxElements, maxDepth = maxDepth)) { element, _ ->
      if (predicate(element)) result += element
      true
    }
    return result
  }
}
