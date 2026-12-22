package com.zerostudio.idea.editor.language.psi

/**
 * Non-physical source fragment with an optional forced resolution scope. The scope is consulted
 * by reference resolution for this fragment and does not mutate the containing project scope.
 */
interface PsiCodeFragment : PsiFile {
  fun forceResolveScope(scope: PsiSearchScope?)
  fun getForcedResolveScope(): PsiSearchScope?
}
