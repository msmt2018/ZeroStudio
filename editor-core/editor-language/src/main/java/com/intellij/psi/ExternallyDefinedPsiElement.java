package com.intellij.psi;

/**
 * PSI element whose semantic ownership belongs to another source location.
 * Diagnostics produced for this element can be redirected to a host element
 * in the current inspection context.
 */
public interface ExternallyDefinedPsiElement extends PsiElement {
  PsiElement getProblemTarget();
}
