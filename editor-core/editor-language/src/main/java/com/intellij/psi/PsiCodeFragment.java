package com.intellij.psi;

import com.intellij.psi.search.GlobalSearchScope;

/** In-memory or embedded code file with an optional forced resolve scope. */
public interface PsiCodeFragment extends PsiFile {
  void forceResolveScope(GlobalSearchScope scope);

  GlobalSearchScope getForcedResolveScope();
}
