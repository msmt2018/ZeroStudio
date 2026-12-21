package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.tree.LanguageElementType
import com.zerostudio.idea.editor.language.tree.LanguageElementTypeId
import java.util.Collections

/** Typed in-memory stub contract. Serialized PsiStubRecord values are not Stub instances. */
interface PsiStub {
  val id: PsiStubId
  val elementTypeId: LanguageElementTypeId
  val parentId: PsiStubId?

  fun getParentStub(): PsiStub?
  fun getChildrenStubs(): List<PsiStub>
  fun getPsi(): PsiElement
}

/** Typed descriptor connecting an element kind, concrete Stub subtype and record codec. */
interface PsiStubElementType<S : PsiStub> : LanguageElementType {
  val stubVersion: Int
  val stubKind: String

  fun createStub(element: PsiElement, fileIdentity: LanguageFileIdentity, parent: PsiStub?): S
  fun serialize(stub: S): PsiStubRecord
  fun deserialize(record: PsiStubRecord, parent: PsiStub?, psi: PsiElement): S

  fun validateStub(stub: S) {
    require(stub.id.stubVersion == stubVersion) { "Stub version does not match element type " + id }
    require(stub.elementTypeId == id) { "Stub type does not match element type " + id }
    require(stub.id.fileIdentity.languageId == languageId) { "Stub language does not match element type " + id }
    val psi = stub.getPsi()
    require(psi.id == stub.id.elementId && psi.kind == stubKind) {
      "Stub.getPsi() does not match the Stub element identity or kind"
    }
    val psiIdentity = (psi as? PsiFile)?.identity
      ?: (psi as? SnapshotPsiElement)?.snapshotIdentity
    if (psiIdentity != null) {
      require(psiIdentity == stub.id.fileIdentity) {
        "Stub.getPsi() resolves into a different document/frontend revision"
      }
    }
    require(stub.parentId == stub.getParentStub()?.id) {
      "Stub parent accessor does not match parentId"
    }
    val childIds = HashSet<PsiStubId>()
    stub.getChildrenStubs().forEach { child ->
      require(childIds.add(child.id)) { "Stub contains duplicate child IDs" }
      require(child.parentId == stub.id) { "Stub child points at a different parent" }
      require(
        child.id.fileIdentity == stub.id.fileIdentity &&
          child.id.stubVersion == stub.id.stubVersion,
      ) { "Stub child belongs to a different file revision or schema version" }
    }
    require(stub.parentId == null || (stub.parentId.fileIdentity == stub.id.fileIdentity && stub.parentId.stubVersion == stub.id.stubVersion)) {
      "Stub parent identity or version does not match its child"
    }
  }

  fun validateElementBinding(stub: S, element: PsiElement, fileIdentity: LanguageFileIdentity) {
    validateStub(stub)
    require(stub.id.fileIdentity == fileIdentity) { "Stub belongs to a different document/frontend revision" }
    require(stub.id.elementId == element.id) { "Stub element ID does not match the PSI element" }
    require(element.kind == stubKind) { "Stub element kind does not match element type " + id }
    val stubPsi = stub.getPsi()
    require(stubPsi.id == element.id && stubPsi.kind == element.kind) {
      "Stub.getPsi() does not resolve to the associated PSI element"
    }
    val resolvedIdentity = (stubPsi as? PsiFile)?.identity
      ?: (stubPsi as? SnapshotPsiElement)?.snapshotIdentity
    if (resolvedIdentity != null) {
      require(resolvedIdentity == fileIdentity) {
        "Stub.getPsi() resolves into a different document/frontend revision"
      }
    }
  }

  fun createValidatedStub(element: PsiElement, fileIdentity: LanguageFileIdentity, parent: PsiStub? = null): S {
    val stub = createStub(element, fileIdentity, parent)
    validateElementBinding(stub, element, fileIdentity)
    require(stub.parentId == parent?.id) { "Created Stub has a different parent identity" }
    return stub
  }

  fun createAndEncode(
    element: PsiElement,
    fileIdentity: LanguageFileIdentity,
    parent: PsiStub?,
  ): Pair<S, PsiStubRecord> {
    val stub = createValidatedStub(element, fileIdentity, parent)
    return stub to encode(stub)
  }

  fun encode(stub: S): PsiStubRecord {
    validateStub(stub)
    val record = serialize(stub)
    validateRecord(record, stub.parentId)
    return record
  }

  fun decode(record: PsiStubRecord, psi: PsiElement, parent: PsiStub? = null): S {
    validateRecord(record, parent?.id)
    val stub = deserialize(record, parent, psi)
    validateStub(stub)
    require(stub.id == record.id) { "Deserializer returned a different stub identity" }
    require(stub.parentId == record.parentId) { "Deserializer returned a different parent identity" }
    return stub
  }

  private fun validateRecord(record: PsiStubRecord, expectedParentId: PsiStubId?) {
    require(record.id.stubVersion == stubVersion) { "Stub record schema version does not match element type " + id }
    require(record.id.fileIdentity.languageId == languageId) { "Stub record language does not match element type " + id }
    require(record.kind == stubKind) { "Stub record kind does not match element type " + id }
    require(record.parentId == expectedParentId) { "Stub record parent does not match the supplied parent stub" }
    require(record.parentId == null || (record.parentId.fileIdentity == record.id.fileIdentity && record.parentId.stubVersion == record.id.stubVersion)) {
      "Stub record parent identity or version does not match its child"
    }
  }
}

/** Element-side typed Stub accessor and deprecated element-type compatibility bridge. */
interface PsiStubBasedElement<S : PsiStub> : PsiElement {
  val stubFileIdentity: LanguageFileIdentity
  fun getStub(): S

  @Deprecated(
    message = "Use getIElementType() for the language-neutral element type descriptor",
    replaceWith = ReplaceWith("getIElementType()"),
  )
  fun getElementType(): PsiStubElementType<S>

  fun getIElementType(): LanguageElementType = getElementType()

  fun validateStubBinding() {
    getElementType().validateElementBinding(getStub(), this, stubFileIdentity)
  }
}

/**
 * Generic production wrapper for a PSI facade and its validated typed Stub.
 *
 * The delegate remains responsible for PSI navigation/text behavior; this wrapper owns no parser
 * resources and only binds the Stub metadata to the exact file/frontend revision and element ID.
 */
class DefaultPsiStubBasedElement<S : PsiStub>(
  private val delegate: PsiElement,
  override val stubFileIdentity: LanguageFileIdentity,
  private val stubValue: S,
  private val elementTypeDescriptor: PsiStubElementType<S>,
) : PsiStubBasedElement<S> {
  init {
    elementTypeDescriptor.validateElementBinding(stubValue, delegate, stubFileIdentity)
  }

  override val id get() = delegate.id
  override val kind get() = delegate.kind
  override val range get() = delegate.range
  override val name get() = delegate.name
  override val parent get() = delegate.parent
  override val isValid get() = delegate.isValid
  override fun children(pageSize: Int) = delegate.children(pageSize)
  override fun findElementAt(byteOffset: Long) = delegate.findElementAt(byteOffset)
  override fun accept(visitor: PsiElementVisitor) = delegate.accept(visitor)
  override fun text(textProvider: PsiTextProvider) = delegate.text(textProvider)

  override fun getStub(): S = stubValue

  @Deprecated(
    message = "Use getIElementType() for the language-neutral element type descriptor",
    replaceWith = ReplaceWith("getIElementType()"),
  )
  override fun getElementType(): PsiStubElementType<S> = elementTypeDescriptor
}

interface PsiStubElementTypeRegistry {
  fun register(type: PsiStubElementType<out PsiStub>)
  fun unregister(languageId: String, id: LanguageElementTypeId): Boolean
  fun find(languageId: String, id: LanguageElementTypeId): PsiStubElementType<out PsiStub>?
  fun findByKind(languageId: String, stubKind: String): PsiStubElementType<out PsiStub>?
  fun all(languageId: String): List<PsiStubElementType<out PsiStub>>
}

class DefaultPsiStubElementTypeRegistry : PsiStubElementTypeRegistry {
  private val lock = Any()
  private val types = LinkedHashMap<Pair<String, LanguageElementTypeId>, PsiStubElementType<out PsiStub>>()

  override fun register(type: PsiStubElementType<out PsiStub>) {
    require(type.languageId.isNotBlank())
    require(type.stubVersion > 0)
    require(type.stubKind.isNotBlank())
    synchronized(lock) {
      val key = type.languageId to type.id
      check(types.values.none {
        it.languageId == type.languageId && it.stubKind == type.stubKind
      }) {
        "PSI Stub kind already registered for language " + type.languageId + ": " + type.stubKind
      }
      check(types.putIfAbsent(key, type) == null) {
        "PSI Stub element type already registered: " + type.languageId + "/" + type.id
      }
    }
  }

  override fun unregister(languageId: String, id: LanguageElementTypeId): Boolean {
    require(languageId.isNotBlank())
    return synchronized(lock) { types.remove(languageId to id) != null }
  }

  override fun find(languageId: String, id: LanguageElementTypeId): PsiStubElementType<out PsiStub>? {
    require(languageId.isNotBlank())
    return synchronized(lock) { types[languageId to id] }
  }

  override fun findByKind(
    languageId: String,
    stubKind: String,
  ): PsiStubElementType<out PsiStub>? {
    require(languageId.isNotBlank())
    require(stubKind.isNotBlank())
    return synchronized(lock) {
      types.values.firstOrNull {
        it.languageId == languageId && it.stubKind == stubKind
      }
    }
  }

  override fun all(languageId: String): List<PsiStubElementType<out PsiStub>> {
    require(languageId.isNotBlank())
    return synchronized(lock) {
      Collections.unmodifiableList(types.values.filter { it.languageId == languageId }.sortedBy { it.id.value })
    }
  }
}