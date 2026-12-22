package com.zerostudio.idea.editor.language.psi

import java.util.IdentityHashMap

/**
 * PSI facade over one AST node. All elements share a single PsiAstTree and bounded source window;
 * no per-node source copy is retained. The wrapper cache preserves object identity within a tree.
 */
class PsiAstElement internal constructor(
  override val project: PsiProject,
  private val tree: PsiAstTree,
  internal val node: PsiAstNode,
  override val parent: PsiAstElement?,
  private val validity: () -> Boolean,
  private val replaceHandler: ((PsiAstElement, PsiTextRange, String) -> PsiElement)?,
  private val wrappers: IdentityHashMap<PsiAstNode, PsiAstElement>,
) : PsiElement {
  private val childCache: List<PsiElement> by lazy(LazyThreadSafetyMode.PUBLICATION) {
    node.children.map { child ->
      synchronized(wrappers) {
        wrappers[child] ?: PsiAstElement(
          project = project,
          tree = tree,
          node = child,
          parent = this,
          validity = validity,
          replaceHandler = replaceHandler,
          wrappers = wrappers,
        ).also { wrappers[child] = it }
      }
    }
  }

  override val text: CharSequence
    get() {
      ensureValid()
      return tree.textOf(node)
    }

  override val textRange: PsiTextRange get() = node.range
  override val isValid: Boolean get() = validity() && !project.isDisposed
  override val children: List<PsiElement> get() {
    ensureValid()
    return childCache
  }

  override val containingFile: PsiFile?
    get() = parent?.containingFile

  override fun replaceText(range: PsiTextRange, newText: String): PsiElement {
    ensureValid()
    require(node.range.contains(range)) { "Replacement range must be inside this PSI element" }
    return replaceHandler?.invoke(this, range, newText)
      ?: throw PsiIncorrectOperationException("AST-backed PSI is immutable; replace through the document transaction")
  }

  override fun accept(visitor: PsiElementVisitor) {
    ensureValid()
    visitor.visitElement(this)
  }

  fun findElementAt(offsetInElement: Int): PsiAstElement? {
    ensureValid()
    if (offsetInElement < 0 || offsetInElement >= node.range.length) return null
    val absoluteOffset = node.range.startOffset + offsetInElement
    val deepest = tree.findDeepestNodeAt(absoluteOffset) ?: return null
    return wrap(deepest)
  }

  private fun wrap(target: PsiAstNode): PsiAstElement {
    synchronized(wrappers) {
      wrappers[target]?.let { return it }
      val parentNode = tree.findParentOf(target)
      val parentElement = parentNode?.let(::wrap)
      return PsiAstElement(
        project = project,
        tree = tree,
        node = target,
        parent = parentElement,
        validity = validity,
        replaceHandler = replaceHandler,
        wrappers = wrappers,
      ).also { wrappers[target] = it }
    }
  }

  private fun ensureValid() {
    if (!isValid) throw PsiInvalidElementException("AST-backed PSI element is no longer valid")
  }

  companion object {
    @JvmStatic
    fun create(
      project: PsiProject,
      tree: PsiAstTree,
      validity: () -> Boolean = { true },
      replaceHandler: ((PsiAstElement, PsiTextRange, String) -> PsiElement)? = null,
    ): PsiAstElement {
      val wrappers = IdentityHashMap<PsiAstNode, PsiAstElement>()
      return PsiAstElement(
        project = project,
        tree = tree,
        node = tree.root,
        parent = null,
        validity = validity,
        replaceHandler = replaceHandler,
        wrappers = wrappers,
      ).also { wrappers[tree.root] = it }
    }
  }
}
