package com.intellij.psi;

import com.intellij.psi.search.GlobalSearchScope;

/** Named package-like element that may map to multiple source directories. */
public interface PsiDirectoryContainer extends PsiNamedElement {
  PsiDirectory[] getDirectories();

  PsiDirectory[] getDirectories(GlobalSearchScope scope);
}
