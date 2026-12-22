package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

/** Performs a language-aware replacement of an element's value text. */
public interface ElementManipulator<T extends PsiElement> {
  T handleContentChange(T element, TextRange range, String newContent)
      throws IncorrectOperationException;

  T handleContentChange(T element, String newContent)
      throws IncorrectOperationException;

  TextRange getRangeInElement(T element);
}
