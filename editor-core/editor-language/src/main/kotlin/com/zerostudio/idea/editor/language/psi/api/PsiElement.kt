package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot

/**
 * Language-neutral PSI-like element contract.
 *
 * This API deliberately excludes IntelliJ project/VFS/AST services. Structure is supplied by a
 * versioned [LanguageStructureSnapshot], and all offsets use UTF-8 byte coordinates.
 */
interface PsiElement {
  val id: ElementId
  val kind: String
  val range: TextRange
  val name: String?
  val parent: PsiElement?
  val isValid: Boolean

  fun children(pageSize: Int = DEFAULT_CHILD_PAGE_SIZE): Sequence<PsiElement>
  fun firstChild(): PsiElement? = children(1).firstOrNull()
  fun lastChild(pageSize: Int = DEFAULT_CHILD_PAGE_SIZE): PsiElement? = children(pageSize).lastOrNull()
  fun findElementAt(byteOffset: Long): PsiElement?
  fun accept(visitor: PsiElementVisitor)
  fun text(textProvider: PsiTextProvider): CharSequence

  companion object {
    const val DEFAULT_CHILD_PAGE_SIZE: Int = 256
  }
}

/** Supplies source text without coupling PSI contracts to a concrete document implementation. */
fun interface PsiTextProvider {
  fun read(range: TextRange): CharSequence
}

abstract class PsiElementVisitor {
  open fun visitElement(element: PsiElement) = Unit
  open fun visitFile(file: PsiFile) = visitElement(file)
  open fun visitNamedElement(element: PsiNamedElement) = visitElement(element)
  open fun visitReferenceElement(element: PsiReferenceElement) = visitElement(element)
}

interface PsiNamedElement : PsiElement {
  val nameIdentifierRange: TextRange?
}

interface PsiReferenceElement : PsiElement {
  fun references(): List<PsiReference>
}

interface PsiFile : PsiElement {
  val identity: LanguageFileIdentity
  val isComplete: Boolean
  val snapshot: LanguageStructureSnapshot
}

/**
 * Immutable facade over neutral structure records. It retains no parser-native node or pointer.
 */
open class SnapshotPsiElement internal constructor(
  final override val id: ElementId,
  protected val structure: LanguageStructureSnapshot,
  private val parentId: ElementId?,
) : PsiElement {

  private fun element(): LanguageElement =
    requireNotNull(structure.find(id)) { "PSI element $id is unavailable in this snapshot" }

  final override val kind: String get() = element().kind.value
  final override val range: TextRange get() = element().range
  final override val name: String? get() = element().name
  final override val parent: PsiElement?
    get() = parentId?.let { parent ->
      val parentRecord = structure.find(parent) ?: return@let null
      SnapshotPsiElement(parent, structure, parentRecord.parentId)
    }
  final override val isValid: Boolean
    get() = runCatching { structure.find(id) != null }.getOrDefault(false)

  override fun children(pageSize: Int): Sequence<PsiElement> {
    require(pageSize > 0) { "pageSize must be positive" }
    return sequence {
      var offset = 0L
      while (true) {
        val page = structure.children(id, offset, pageSize)
        page.elements.forEach { child -> yield(SnapshotPsiElement(child.id, structure, id)) }
        val next = page.nextOffset ?: break
        check(next > offset) { "Structure snapshot returned a non-advancing child page" }
        offset = next
      }
    }
  }

  override fun findElementAt(byteOffset: Long): PsiElement? {
    val ownRange = range
    if (byteOffset < ownRange.start.byteOffset || byteOffset >= ownRange.end.byteOffset) return null
    var current: PsiElement = this
    while (true) {
      val child = current.children()
        .filter { byteOffset >= it.range.start.byteOffset && byteOffset < it.range.end.byteOffset }
        .minByOrNull { it.range.end.byteOffset - it.range.start.byteOffset }
        ?: return current
      current = child
    }
  }

  override fun accept(visitor: PsiElementVisitor) {
    visitor.visitElement(this)
  }

  override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
}

class SnapshotPsiFile internal constructor(
  structure: LanguageStructureSnapshot,
) : SnapshotPsiElement(structure.rootId, structure, null), PsiFile {
  override val identity: LanguageFileIdentity get() = structure.identity
  override val isComplete: Boolean get() = structure.isComplete
  override val snapshot: LanguageStructureSnapshot get() = structure

  override fun accept(visitor: PsiElementVisitor) {
    visitor.visitFile(this)
  }
}

/** Creates a file facade while preserving the exact frontend/document revision. */
fun LanguageStructureSnapshot.asPsiFile(): PsiFile = SnapshotPsiFile(this)
