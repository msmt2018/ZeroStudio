package com.zerostudio.idea.editor.language.psi

/** Creates a fresh view provider for a VFS file and its selected base language. */
fun interface FileViewProviderFactory {
  fun createFileViewProvider(
    file: PsiVirtualFile,
    language: PsiLanguage?,
    manager: PsiManager,
    eventSystemEnabled: Boolean,
  ): FileViewProvider
}
