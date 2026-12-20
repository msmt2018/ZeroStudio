package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/** Result of resolving a reference against one immutable language snapshot. */
interface PsiResolveResult {
  val element: PsiElement?
  val isValid: Boolean
}

/** A single-target reference; range is relative to the referencing element. */
interface PsiReference {
  val element: PsiElement
  val rangeInElement: TextRange
  val canonicalText: String
  val isSoft: Boolean

  fun resolve(): PsiElement?

  fun isReferenceTo(target: PsiElement): Boolean {
    val resolved = resolve() ?: return false
    return resolved.id == target.id &&
      resolved.range.start.byteOffset == target.range.start.byteOffset
  }

  fun variants(): List<PsiCompletionVariant> = emptyList()
}

/** Completion candidate without a dependency on an editor UI or lookup implementation. */
data class PsiCompletionVariant(
  val lookupText: String,
  val typeText: String? = null,
  val target: PsiElement? = null,
) {
  init {
    require(lookupText.isNotBlank())
  }
}

/** Multi-target reference used by overloads, imports and ambiguous symbols. */
interface PsiPolyVariantReference : PsiReference {
  fun multiResolve(): List<PsiResolveResult>

  override fun resolve(): PsiElement? =
    multiResolve().firstOrNull { it.isValid }?.element
}

/** Immutable resolve result. */
data class SnapshotPsiResolveResult(
  override val element: PsiElement?,
  override val isValid: Boolean = element?.isValid == true,
) : PsiResolveResult {
  init {
    require(!isValid || element != null)
  }
}

/** Creates a stable defensive copy of resolution candidates. */
fun immutableResolveResults(values: Collection<PsiResolveResult>): List<PsiResolveResult> =
  Collections.unmodifiableList(values.toList())
