package com.intellij.psi;

/**
 * Returns false to stop traversal immediately; true continues with the next
 * element. Implementations must not retain elements beyond their PSI generation.
 */
@FunctionalInterface
public interface PsiElementProcessor<T extends PsiElement> {
  boolean execute(T element);
}
