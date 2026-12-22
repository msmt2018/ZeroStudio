package com.intellij.psi;

/** File-system item representing a package prefix rooted at a concrete directory. */
public interface PackagePrefixFileSystemItem extends PsiFileSystemItem {
  PsiDirectory getDirectory();
}
