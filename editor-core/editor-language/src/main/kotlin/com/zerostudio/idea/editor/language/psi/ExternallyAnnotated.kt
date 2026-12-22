package com.zerostudio.idea.editor.language.psi

/**
 * Redirects diagnostics produced for a synthetic/injected element to a range in its physical host.
 * Returning null explicitly suppresses publication of the diagnostic for this element.
 */
fun interface ExternallyAnnotated {
  fun getAnnotationRegion(): PsiTextRange?
}
