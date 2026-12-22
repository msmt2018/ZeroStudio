package com.zerostudio.idea.editor.language.psi

/** An injected PSI element physically owned by another file or declaration. */
interface ExternallyDefinedPsiElement : PsiElement {
  /** Element to which diagnostics for this injected element should be redirected, if any. */
  fun getProblemTarget(): PsiElement?
}
