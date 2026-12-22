package com.intellij.psi;

import com.intellij.model.psi.UrlReferenceHost;
import com.intellij.psi.tree.IElementType;

/** Comment element retaining its lexical token type. */
public interface PsiComment extends PsiElement, UrlReferenceHost {
  IElementType getTokenType();
}
