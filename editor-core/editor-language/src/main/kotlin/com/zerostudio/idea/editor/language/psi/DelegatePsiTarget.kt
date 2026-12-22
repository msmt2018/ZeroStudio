package com.zerostudio.idea.editor.language.psi

/**
 * Navigation target delegating identity and validity to an element's navigation element.
 * Declared-name ranges are relative to the navigation element's text.
 */
open class DelegatePsiTarget(element: PsiElement) : PsiNavigationTarget {
  private val navigationElement: PsiElement = element.getNavigationElement()

  override val isValid: Boolean get() = navigationElement.isValid
  override fun getNavigationElement(): PsiElement = navigationElement

  fun getTextOffset(): Int {
    val declared = (this as? PsiDeclaredTarget)?.getNameIdentifierRange()
    return if (declared != null) navigationElement.textRange.startOffset + declared.startOffset
    else navigationElement.textOffset
  }

  override fun canNavigate(): Boolean = navigationElement.isValid &&
    navigationElement.project.navigationService.canNavigate(navigationElement)

  override fun canNavigateToSource(): Boolean = canNavigate()

  override fun navigate(requestFocus: Boolean) {
    if (canNavigate()) navigationElement.project.navigationService.navigate(
      navigationElement, getTextOffset(), requestFocus,
    )
  }

  override fun equals(other: Any?): Boolean =
    this === other || (other != null && javaClass == other.javaClass &&
      navigationElement == (other as DelegatePsiTarget).navigationElement)

  override fun hashCode(): Int = navigationElement.hashCode()
}

interface PsiNavigationTarget {
  val isValid: Boolean
  fun getNavigationElement(): PsiElement
  fun canNavigate(): Boolean
  fun canNavigateToSource(): Boolean
  fun navigate(requestFocus: Boolean)
}

interface PsiDeclaredTarget {
  fun getNameIdentifierRange(): PsiTextRange?
}
