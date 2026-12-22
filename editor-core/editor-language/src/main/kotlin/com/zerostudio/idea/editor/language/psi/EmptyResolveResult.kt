package com.zerostudio.idea.editor.language.psi

/** Immutable negative resolution result shared by all unresolved references. */
object EmptyResolveResult : ResolveResult {
  @JvmField val INSTANCE: ResolveResult = this
  override val element: PsiElement? get() = null
  override val isValidResult: Boolean get() = false
}
