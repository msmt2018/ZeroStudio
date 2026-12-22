package com.zerostudio.idea.editor.language.psi

/** PSI element that also exposes navigation-item semantics. */
interface NavigatablePsiElement : PsiElement, PsiNavigationTarget {
  companion object { @JvmField val EMPTY_NAVIGATABLE_ELEMENT_ARRAY: Array<NavigatablePsiElement> = emptyArray() }
}
