package com.zerostudio.idea.editor.language.psi

/** Documentation comment that can identify the declaration it documents. */
interface PsiDocCommentBase : PsiComment {
  fun getOwner(): PsiElement?
}
