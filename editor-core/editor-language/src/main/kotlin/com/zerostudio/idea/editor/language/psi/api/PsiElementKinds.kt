package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange

/** Element whose name is represented by a distinct identifier range in source text. */
interface PsiNameIdentifierOwner : PsiNamedElement {
  override val nameIdentifierRange: TextRange?
}

/** Comment node with a frontend-defined token kind. */
interface PsiComment : PsiElement {
  val tokenKind: String
}

/** Whitespace/trivia node. */
interface PsiWhiteSpace : PsiElement

/** Recoverable syntax error node. */
interface PsiErrorElement : PsiElement {
  val errorDescription: String
}

/** Synthetic or generated element that has no direct source spelling. */
interface PsiSyntheticElement : PsiElement {
  val originDescription: String
}

/** Marker for declarations that can be navigated to by name. */
interface PsiNavigatableElement : PsiNamedElement {
  val navigationRange: TextRange
}

/** Visitor implementation with explicit dispatch for common element categories. */
abstract class PsiLanguageElementVisitor : PsiElementVisitor() {
  open fun visitComment(element: PsiComment) = visitElement(element)
  open fun visitWhiteSpace(element: PsiWhiteSpace) = visitElement(element)
  open fun visitErrorElement(element: PsiErrorElement) = visitElement(element)
  open fun visitSyntheticElement(element: PsiSyntheticElement) = visitElement(element)
  open fun visitNavigatableElement(element: PsiNavigatableElement) = visitNamedElement(element)
}
