package com.intellij.psi;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;

/**
 * Project-scoped PSI lifecycle facade. Implementations are constructed and
 * owned by ZeroStudio project composition; no static service locator exists.
 */
public interface PsiManager extends AutoCloseable {
  Project getProject();

  PsiFile findFile(VirtualFile file);

  PsiDirectory findDirectory(VirtualFile file);

  FileViewProvider findViewProvider(VirtualFile file);

  boolean areElementsEquivalent(PsiElement first, PsiElement second);

  boolean isDisposed();

  @Override
  void close();
}
