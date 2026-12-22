package com.intellij.psi;

/** Result of resolving a PSI reference. */
public interface ResolveResult {
  PsiElement getElement();

  boolean isValidResult();
}
