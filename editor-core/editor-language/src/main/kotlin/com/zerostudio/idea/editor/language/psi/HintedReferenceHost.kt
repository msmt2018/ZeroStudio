package com.zerostudio.idea.editor.language.psi

/** Allows reference hosts to avoid constructing references that cannot match a query. */
interface HintedReferenceHost : PsiElement {
  fun getReferences(hints: PsiReferenceHints): Array<PsiReference>

  /**
   * Return false only when this element can prove that no ancestor can contribute a reference
   * matching these hints. Returning true is conservative and preserves normal parent traversal.
   */
  fun shouldAskParentForReferences(hints: PsiReferenceHints): Boolean
}

data class PsiReferenceHints(
  val offsetInElement: Int? = null,
  val target: PsiElement? = null,
) {
  init { require(offsetInElement == null || offsetInElement >= 0) }
}
