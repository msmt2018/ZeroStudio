package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;

/** Common PSI abstraction for files and directories. */
public interface PsiFileSystemItem extends PsiCheckedRenameElement, NavigatablePsiElement {
  boolean isDirectory();

  @Override
  PsiFileSystemItem getParent();

  VirtualFile getVirtualFile();

  boolean processChildren(PsiElementProcessor<? super PsiFileSystemItem> processor);
}
