package com.zerostudio.idea.editor.language.psi

/** Immutable negative resolution result shared by all unresolved references. */
class EmptyResolveResult private constructor() : ResolveResult {
  override val element: PsiElement? get() = null
  override val isValidResult: Boolean get() = false

  companion object {
    @JvmField val INSTANCE: ResolveResult = EmptyResolveResult()
  }
}
