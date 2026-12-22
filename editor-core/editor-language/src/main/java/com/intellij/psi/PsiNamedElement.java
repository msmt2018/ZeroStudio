package com.intellij.psi;

import com.intellij.util.IncorrectOperationException;

/** A structural PSI element with a language-defined name. */
public interface PsiNamedElement extends PsiElement {
  String getName();

  PsiElement setName(String name) throws IncorrectOperationException;
}
