package com.intellij.psi;

import com.intellij.psi.search.GlobalSearchScope;

/** Supplies a non-default resolve scope for a PSI file. */
public interface FileResolveScopeProvider {
  GlobalSearchScope getFileResolveScope();

  boolean ignoreReferencedElementAccessibility();
}
