package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity

/** Stable logical pointer target; never stores a parser-native node or a live PSI object. */
data class PsiElementAnchor(
  val fileIdentity: LanguageFileIdentity,
  val elementId: ElementId,
  val expectedRangeStart: Long,
  val expectedRangeEnd: Long,
  val kind: String,
  val name: String?,
) {
  init {
    require(expectedRangeStart >= 0L)
    require(expectedRangeEnd >= expectedRangeStart)
    require(kind.isNotBlank())
  }

  companion object {
    fun from(element: PsiElement, file: PsiFile): PsiElementAnchor {
      val elementIdentity = when (element) {
        is SnapshotPsiElement -> element.snapshotIdentity
        is PsiFile -> element.identity
        else -> null
      }
      require(element === file || elementIdentity == file.identity) {
        "Cannot create a smart pointer anchor for an element outside the supplied PSI file"
      }
      require(element.range.end.byteOffset >= element.range.start.byteOffset)
      return PsiElementAnchor(
        fileIdentity = file.identity,
        elementId = element.id,
        expectedRangeStart = element.range.start.byteOffset,
        expectedRangeEnd = element.range.end.byteOffset,
        kind = element.kind,
        name = element.name,
      )
    }
  }
}

enum class PsiPointerResolutionStatus {
  RESOLVED,
  FILE_UNAVAILABLE,
  ELEMENT_DELETED,
  AMBIGUOUS,
  VERSION_UNAVAILABLE,
  CLOSED,
}

data class PsiPointerResolution(
  val element: PsiElement?,
  val status: PsiPointerResolutionStatus,
) {
  init {
    require((status == PsiPointerResolutionStatus.RESOLVED) == (element != null))
  }
}

/** Rebinds an anchor against the latest committed PSI snapshot. */
fun interface PsiElementAnchorResolver {
  suspend fun resolve(anchor: PsiElementAnchor): PsiPointerResolution
}

interface PsiSmartElementPointer<E : PsiElement> {
  val anchor: PsiElementAnchor
  suspend fun element(): E?
  suspend fun resolution(): PsiPointerResolution
}

/**
 * Pointer implementation delegates rebinding to the language platform. It retains only immutable
 * identity metadata, so reparses can invalidate/rebind it without keeping old snapshots alive.
 */
class DefaultPsiSmartElementPointer<E : PsiElement>(
  override val anchor: PsiElementAnchor,
  private val resolver: PsiElementAnchorResolver,
  private val typeCheck: (PsiElement) -> E?,
) : PsiSmartElementPointer<E> {

  override suspend fun resolution(): PsiPointerResolution {
    val result = resolver.resolve(anchor)
    if (result.status != PsiPointerResolutionStatus.RESOLVED) return result
    val typed = typeCheck(requireNotNull(result.element))
      ?: return PsiPointerResolution(null, PsiPointerResolutionStatus.ELEMENT_DELETED)
    return PsiPointerResolution(typed, PsiPointerResolutionStatus.RESOLVED)
  }

  @Suppress("UNCHECKED_CAST")
  override suspend fun element(): E? = resolution().element as? E
}

/** Range pointer for a source region, independent of a particular syntax node identity. */
data class PsiFileRangeAnchor(
  val documentId: String,
  val documentVersion: DocumentVersion,
  val startByte: Long,
  val endByte: Long,
) {
  init {
    require(documentId.isNotBlank())
    require(startByte >= 0L)
    require(endByte >= startByte)
  }
}
