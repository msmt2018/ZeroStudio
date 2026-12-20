package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange

/** Named element with a stable language-level qualified name. */
interface PsiQualifiedNamedElement : PsiNamedElement {
  val qualifiedName: String?
}

/** Optional presentation data; UI clients may ignore it without affecting semantics. */
interface PsiNamedElementWithCustomPresentation : PsiNamedElement {
  val presentation: PsiElementPresentation
}

data class PsiElementPresentation(
  val presentableText: String,
  val locationText: String? = null,
  val iconKey: String? = null,
) {
  init {
    require(presentableText.isNotBlank())
  }
}

/** Navigation target that can be mapped to a source range. */
interface PsiTarget {
  val targetElement: PsiElement
  val targetRange: TextRange
}

interface PsiNavigatable : PsiTarget {
  val canNavigate: Boolean
  fun navigationLocation(): PsiFileRange?
}

/** A reference with a qualified textual form. */
interface PsiQualifiedReference : PsiReference {
  val qualifiedName: String?
  val qualifierRange: TextRange?
}

/** Element that owns one or more qualified references. */
interface PsiQualifiedReferenceElement : PsiReferenceElement {
  fun qualifiedReferences(): List<PsiQualifiedReference>
}

/** List-like syntax node exposing indexed child access without requiring tree materialization. */
interface PsiListLikeElement : PsiElement {
  val itemCount: Long
  fun itemAt(index: Long): PsiElement?
}

/** Literal node with a frontend-decoded semantic value. */
interface PsiLiteralValue : PsiElement {
  val literalValue: Any?
  val literalKind: String
}

/** Documentation comment associated with a declaration by a language adapter. */
interface PsiDocComment : PsiComment {
  val documentationText: CharSequence
  val owner: PsiNamedElement?
}

/** Source provenance that remains independent from concrete parser implementations. */
interface PsiOriginInfoAwareElement : PsiElement {
  val origin: PsiElementOrigin
}

enum class PsiElementOrigin {
  SOURCE,
  GENERATED,
  INJECTED,
  DECOMPILED,
  SYNTHETIC,
}

/** Large source file marker; clients should prefer bounded range reads and paged structure. */
interface PsiLargeFile : PsiFile {
  val estimatedByteLength: Long
  val preferredPageSizeBytes: Int
}

/** Binary file facade deliberately has no source-text contract. */
interface PsiBinaryFile : PsiFileSystemItem {
  val contentType: String?
  suspend fun readBytes(offset: Long, length: Int): ByteArray
}

/** A file that exposes plain text without a language-specific syntax tree. */
interface PsiPlainTextFile : PsiSourceFile {
  val textEncoding: String
}
