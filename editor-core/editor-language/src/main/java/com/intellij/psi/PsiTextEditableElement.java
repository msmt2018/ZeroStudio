package com.intellij.psi;

import com.intellij.openapi.util.TextRange;
import com.intellij.util.IncorrectOperationException;

/**
 * Capability implemented by PSI nodes whose text can be changed through the
 * owning ZeroStudio Document transaction. Implementations must reject stale
 * PSI generations and return the element in the committed replacement generation.
 */
public interface PsiTextEditableElement extends PsiElement {
  PsiElement replaceText(TextRange rangeInElement, String replacement)
      throws IncorrectOperationException;
}
