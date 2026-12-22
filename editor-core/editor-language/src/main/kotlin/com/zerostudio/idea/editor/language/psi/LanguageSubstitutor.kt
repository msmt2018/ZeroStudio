package com.zerostudio.idea.editor.language.psi

/** Selects an alternate parser language for a VFS file in a project context. */
abstract class LanguageSubstitutor {
  abstract fun getLanguage(file: PsiVirtualFile, project: PsiProject): PsiLanguage?
}
