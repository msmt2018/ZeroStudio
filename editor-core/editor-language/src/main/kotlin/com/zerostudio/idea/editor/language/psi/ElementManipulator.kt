package com.zerostudio.idea.editor.language.psi

/** Reads and replaces the value range of a PSI element. */
interface ElementManipulator<T : PsiElement> {
  fun handleContentChange(element: T, range: PsiTextRange, newContent: String): T?
  fun handleContentChange(element: T, newContent: String): T?
  fun getRangeInElement(element: T): PsiTextRange
}
