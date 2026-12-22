package com.intellij.psi;

/**
 * Element originating from a compiled or otherwise non-source artifact.
 * Mirror creation is delegated to a language decompiler provider.
 */
public interface PsiCompiledElement extends PsiElement {
  PsiElement getMirror();

  default PsiElement getCachedMirror() {
    return null;
  }
}
