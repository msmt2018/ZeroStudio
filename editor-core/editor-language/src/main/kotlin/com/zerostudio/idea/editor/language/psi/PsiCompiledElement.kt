package com.zerostudio.idea.editor.language.psi

/** Element originating from a compiled/binary artifact rather than editable source text. */
interface PsiCompiledElement : PsiElement {
  /** Returns a source-like mirror, creating/decompiling it when the runtime supports that action. */
  fun getMirror(): PsiElement?

  /** Returns only an already-created mirror; this method must never trigger decompilation. */
  fun getCachedMirror(): PsiElement? = null
}
