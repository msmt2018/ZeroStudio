package com.zerostudio.idea.editor.language.psi

/** Reference whose semantic token is composed of multiple disjoint host text ranges. */
interface MultiRangeReference : PsiReference {
  fun getRanges(): List<PsiTextRange>
}
