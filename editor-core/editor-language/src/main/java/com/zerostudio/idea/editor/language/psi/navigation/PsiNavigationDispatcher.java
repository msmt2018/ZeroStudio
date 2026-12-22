package com.zerostudio.idea.editor.language.psi.navigation;

import com.intellij.psi.PsiElement;

/** Host-owned navigation endpoint for PSI elements. */
public interface PsiNavigationDispatcher {
  void navigate(PsiElement element, int textOffset, boolean requestFocus);

  boolean canNavigate(PsiElement element);

  boolean canNavigateToSource(PsiElement element);
}
