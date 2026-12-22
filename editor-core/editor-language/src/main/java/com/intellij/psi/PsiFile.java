package com.intellij.psi;

import com.intellij.openapi.vfs.VirtualFile;

/** PSI root associated with one file identity and one document version. */
public interface PsiFile extends PsiFileSystemItem {
  PsiFile[] EMPTY_ARRAY = new PsiFile[0];

  @Override
  default boolean isDirectory() {
    return false;
  }

  @Override
  VirtualFile getVirtualFile();

  FileViewProvider getViewProvider();

  long getModificationStamp();

  default PsiDirectory getContainingDirectory() {
    PsiFileSystemItem parent = getParent();
    return parent instanceof PsiDirectory ? (PsiDirectory) parent : null;
  }

  default PsiFile getOriginalFile() {
    return this;
  }

  default boolean isPhysical() {
    FileViewProvider provider = getViewProvider();
    return provider != null && provider.correspondsToRealFile();
  }
}
