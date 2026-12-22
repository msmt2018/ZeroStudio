package com.zerostudio.idea.editor.language.psi

/** Supplies non-default resolution scope for elements in a file. */
interface FileResolveScopeProvider {
  fun getFileResolveScope(): PsiSearchScope
  fun ignoreReferencedElementAccessibility(): Boolean
}
