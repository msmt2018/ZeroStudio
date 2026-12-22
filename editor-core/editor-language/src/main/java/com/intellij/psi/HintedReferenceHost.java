package com.intellij.psi;

/** Reference host that can use query hints to avoid constructing irrelevant references. */
public interface HintedReferenceHost extends PsiElement {
  PsiReference[] getReferences(PsiReferenceService.Hints hints);

  boolean shouldAskParentForReferences(PsiReferenceService.Hints hints);
}
