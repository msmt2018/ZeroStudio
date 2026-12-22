package com.intellij.psi;

/** Navigable semantic target backed by one PSI element generation. */
public interface PsiTarget {
  void navigate(boolean requestFocus);

  boolean canNavigate();

  boolean canNavigateToSource();

  PsiElement getNavigationElement();

  boolean isValid();
}
