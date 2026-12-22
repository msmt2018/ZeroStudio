package com.zerostudio.idea.editor.language.psi

/** File-system item representing a package prefix rooted at a concrete directory. */
interface PackagePrefixFileSystemItem : PsiFileSystemItem {
  fun getDirectory(): PsiDirectory
}
