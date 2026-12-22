package com.intellij.psi;

/** Documentation comment that can identify the declaration it documents. */
public interface PsiDocCommentBase extends PsiComment {
  PsiElement getOwner();
}
