package com.zerostudio.idea.editor.language.psi

/**
 * PSI element that also exposes navigation-item semantics.
 *
 * The default navigation element is the PSI element itself. Implementations that wrap another
 * source element may override this method to return the delegated source element.
 */
interface NavigatablePsiElement : PsiElement, PsiNavigationTarget {
  override fun getNavigationElement(): PsiElement = this

  companion object {
    @JvmField
    val EMPTY_NAVIGATABLE_ELEMENT_ARRAY: Array<NavigatablePsiElement> = emptyArray()
  }
}
