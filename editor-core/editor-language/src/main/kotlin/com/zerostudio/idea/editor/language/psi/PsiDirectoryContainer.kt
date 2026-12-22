package com.zerostudio.idea.editor.language.psi

/** Named package-like element that may map to multiple source-root directories. */
interface PsiDirectoryContainer : PsiNamedElement {
  fun getDirectories(): Array<PsiDirectory>
  fun getDirectories(scope: PsiSearchScope): Array<PsiDirectory>
}
