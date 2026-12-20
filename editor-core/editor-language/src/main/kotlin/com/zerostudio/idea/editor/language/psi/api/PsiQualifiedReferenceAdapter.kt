package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange
import java.util.Collections

/**
 * Decorates a normal reference with language-neutral qualified-name metadata.
 *
 * Both ranges are relative to [PsiReference.element]. The qualifier range must be contained in
 * the complete reference range; a null qualifier denotes an unqualified name.
 */
class DefaultPsiQualifiedReference(
  private val delegate: PsiReference,
  override val qualifiedName: String?,
  override val qualifierRange: TextRange?,
) : PsiQualifiedReference {
  override val element: PsiElement get() = delegate.element
  override val rangeInElement: TextRange get() = delegate.rangeInElement
  override val canonicalText: String get() = delegate.canonicalText
  override val isSoft: Boolean get() = delegate.isSoft

  init {
    require(qualifiedName == null || qualifiedName.isNotBlank())
    qualifierRange?.let { qualifier ->
      require(
        qualifier.start.byteOffset >= rangeInElement.start.byteOffset &&
          qualifier.end.byteOffset <= rangeInElement.end.byteOffset,
      ) { "Qualifier range must be contained in the reference range" }
    }
  }

  override fun resolve(): PsiElement? = delegate.resolve()

  override fun isReferenceTo(target: PsiElement): Boolean =
    delegate.isReferenceTo(target)

  override fun variants(): List<PsiCompletionVariant> =
    Collections.unmodifiableList(delegate.variants().toList())
}

/** Builds a qualified-reference facade without changing the original reference provider. */
fun PsiReference.withQualifiedName(
  qualifiedName: String?,
  qualifierRange: TextRange? = null,
): PsiQualifiedReference = DefaultPsiQualifiedReference(this, qualifiedName, qualifierRange)

/**
 * Immutable segment descriptor for a qualified name. Segments preserve source order and gaps
 * (such as whitespace or comments) are intentionally not included in their ranges.
 */
data class PsiQualifiedNameSegment(
  val text: String,
  val rangeInElement: TextRange,
) {
  init {
    require(text.isNotBlank())
    require(!rangeInElement.isEmpty)
  }
}

/** Validated decomposition of a qualified reference into source-ordered segments. */
class PsiQualifiedNameSegments(
  segments: Collection<PsiQualifiedNameSegment>,
  val separator: String = ".",
) {
  val segments: List<PsiQualifiedNameSegment> =
    Collections.unmodifiableList(segments.toList())

  init {
    require(this.segments.isNotEmpty())
    require(separator.isNotEmpty())
    var previousEnd = -1L
    this.segments.forEach { segment ->
      require(segment.rangeInElement.start.byteOffset >= previousEnd) {
        "Qualified-name segments must be ordered and non-overlapping"
      }
      previousEnd = segment.rangeInElement.end.byteOffset
    }
  }

  val qualifiedName: String
    get() = segments.joinToString(separator) { it.text }

  val rangeInElement: TextRange
    get() = TextRange(
      segments.first().rangeInElement.start,
      segments.last().rangeInElement.end,
    )
}
