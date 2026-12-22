package com.intellij.psi;

/** Immutable singleton representing an unresolved reference result. */
public final class EmptyResolveResult implements ResolveResult {
  public static final ResolveResult INSTANCE = new EmptyResolveResult();

  private EmptyResolveResult() {
  }

  @Override
  public PsiElement getElement() {
    return null;
  }

  @Override
  public boolean isValidResult() {
    return false;
  }
}
