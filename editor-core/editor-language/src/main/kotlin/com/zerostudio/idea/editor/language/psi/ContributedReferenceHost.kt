package com.zerostudio.idea.editor.language.psi

/** Element whose references are supplied by registered reference contributors. */
interface ContributedReferenceHost : PsiElement {
  override fun getReferences(): Array<PsiReference>
}
