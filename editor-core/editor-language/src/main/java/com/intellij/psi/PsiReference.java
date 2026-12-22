package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

/** A version-bound source reference to one or more PSI declarations. */
public interface PsiReference {
  PsiReference[] EMPTY_ARRAY = new PsiReference[0];

  PsiElement getElement();

  TextRange getRangeInElement();

  PsiElement resolve();

  boolean isSoft();

  String getCanonicalText();

  PsiElement handleElementRename(String newElementName) throws IncorrectOperationException;

  PsiElement bindToElement(PsiElement element) throws IncorrectOperationException;

  boolean isReferenceTo(PsiElement element);

  Object[] getVariants();
}
