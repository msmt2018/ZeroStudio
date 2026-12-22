package com.intellij.psi;

import com.intellij.util.IncorrectOperationException;

/** Rename validation that performs no mutation. */
public interface PsiCheckedRenameElement extends PsiNamedElement {
  void checkSetName(String name) throws IncorrectOperationException;
}
