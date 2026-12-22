package com.intellij.psi;

/**
 * PSI element that can expose a decoded subrange as an embedded-language input.
 * The language injection runtime owns fragment tracking and edit transactions.
 */
public interface PsiLanguageInjectionHost extends PsiElement {
  boolean isValidHost();

  PsiLanguageInjectionHost updateText(String text);

  LiteralTextEscaper<? extends PsiLanguageInjectionHost> createLiteralTextEscaper();
}
