package com.intellij.psi;

/**
 * PSI element whose references are augmented by registered ZeroStudio
 * reference providers. The reference service owns aggregation and ordering.
 */
public interface ContributedReferenceHost extends PsiElement {
  @Override
  PsiReference[] getReferences();
}
