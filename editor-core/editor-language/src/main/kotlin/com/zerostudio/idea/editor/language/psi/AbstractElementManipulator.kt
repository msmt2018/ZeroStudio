package com.zerostudio.idea.editor.language.psi

/**
 * Default manipulator for elements whose complete text is the editable value.
 * The actual mutation is delegated to the element's ZeroStudio edit implementation.
 */
abstract class AbstractElementManipulator<T : PsiElement> : ElementManipulator<T> {
  override fun getRangeInElement(element: T): PsiTextRange = PsiTextRange.from(0, element.textLength)

  override fun handleContentChange(element: T, newContent: String): T =
    handleContentChange(element, getRangeInElement(element), newContent)

  override fun handleContentChange(element: T, range: PsiTextRange, newContent: String): T {
    requireRange(element, range)
    @Suppress("UNCHECKED_CAST")
    return element.replaceText(range, newContent) as T
  }

  protected fun requireRange(element: PsiElement, range: PsiTextRange) {
    val bounds = PsiTextRange.from(0, element.textLength)
    require(bounds.contains(range)) { "Manipulator range $range is outside element range $bounds" }
  }
}
