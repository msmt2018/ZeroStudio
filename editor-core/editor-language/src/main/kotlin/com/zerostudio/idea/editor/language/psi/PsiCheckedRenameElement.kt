package com.zerostudio.idea.editor.language.psi

/** Named element capable of validating a rename without applying any mutation. */
interface PsiCheckedRenameElement : PsiNamedElement {
  fun checkSetName(name: String)
}
