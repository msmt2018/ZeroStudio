package com.zerostudio.idea.editor.language.psi

/**
 * Stable hint contract for inspection traversal. The class set must not depend on per-run settings;
 * the visitor must implement visitElement because matching nodes are dispatched through it.
 */
interface HintedPsiElementVisitor {
  fun getHintPsiElements(): List<Class<out PsiElement>>
}
