package com.intellij.psi;

/** Compiled file with an associated decompiled PSI representation. */
public interface PsiCompiledFile extends PsiFile, PsiCompiledElement {
  PsiFile getDecompiledPsiFile();
}
