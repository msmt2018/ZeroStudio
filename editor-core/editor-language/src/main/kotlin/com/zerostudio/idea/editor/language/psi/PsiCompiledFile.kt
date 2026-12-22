package com.zerostudio.idea.editor.language.psi

/** Compiled file with a language-level decompiled PSI representation. */
interface PsiCompiledFile : PsiFile, PsiCompiledElement {
  fun getDecompiledPsiFile(): PsiFile
}
