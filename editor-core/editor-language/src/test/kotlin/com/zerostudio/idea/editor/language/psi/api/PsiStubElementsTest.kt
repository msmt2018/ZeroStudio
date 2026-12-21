package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.tree.LanguageElementShape
import com.zerostudio.idea.editor.language.tree.LanguageElementTypeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiStubElementsTest {
  private data class TestStub(
    override val id: PsiStubId,
    override val elementTypeId: LanguageElementTypeId,
    override val parentId: PsiStubId?,
    val name: String,
    private val psi: PsiElement,
    private val parentStub: PsiStub?,
    private val children: List<PsiStub> = emptyList(),
  ) : PsiStub {
    override fun getParentStub(): PsiStub? = parentStub
    override fun getChildrenStubs(): List<PsiStub> = children
    override fun getPsi(): PsiElement = psi
  }

  private class TestStubType : PsiStubElementType<TestStub> {
    override val id = LanguageElementTypeId("kotlin.class.stub")
    override val languageId = "kotlin"
    override val debugName = "Kotlin class stub"
    override val shape = LanguageElementShape.COMPOSITE
    override val stubVersion = 3
    override val stubKind = "class"

    override fun createStub(element: PsiElement, fileIdentity: LanguageFileIdentity, parent: PsiStub?): TestStub =
      TestStub(
        id = PsiStubId(fileIdentity, element.id, stubVersion),
        elementTypeId = id,
        parentId = parent?.id,
        name = requireNotNull(element.name),
        psi = element,
        parentStub = parent,
      )

    override fun serialize(stub: TestStub): PsiStubRecord = PsiStubRecord(
      id = stub.id, parentId = stub.parentId, kind = stubKind, name = stub.name,
      qualifiedName = "sample." + stub.name,
    )

    override fun deserialize(
      record: PsiStubRecord,
      parent: PsiStub?,
      psi: PsiElement,
    ): TestStub = TestStub(
      id = record.id,
      elementTypeId = id,
      parentId = parent?.id,
      name = requireNotNull(record.name),
      psi = psi,
      parentStub = parent,
    )
  }

  private class Element(
    override val id: ElementId,
    override val kind: String,
    override val name: String?,
    override val range: TextRange,
  ) : PsiElement {
    override val parent: PsiElement? = null
    override val isValid = true
    override fun children(pageSize: Int): Sequence<PsiElement> { require(pageSize > 0); return emptySequence() }
    override fun findElementAt(byteOffset: Long): PsiElement? = takeIf { byteOffset >= range.start.byteOffset && byteOffset < range.end.byteOffset }
    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
  }

  private val identity = LanguageFileIdentity(
    DocumentId("typed-stub-doc"), DocumentVersion(2L), "kotlin", FrontendId("kotlin.frontend"), "frontend-r2",
  )

  private fun element() = Element(
    ElementId("class-element"), "class", "Sample", TextRange(TextOffset(0L), TextOffset(6L)),
  )

  @Test
  fun genericStubRoundTripsThroughValidatedRecordCodec() {
    val type = TestStubType()
    val element = element()
    val stub = type.createValidatedStub(element, identity)
    val record = type.encode(stub)
    val restored = type.decode(record, element)
    assertEquals(stub, restored)
    assertEquals(stub.id, record.id)
    assertEquals("Sample", record.name)
  }

  @Test
  fun elementSideStubAccessorAndDeprecatedTypeDelegateStayConsistent() {
    val type = TestStubType()
    val element = element()
    val stub = type.createValidatedStub(element, identity)
    val backed = DefaultPsiStubBasedElement(element, identity, stub, type)
    backed.validateStubBinding()
    assertSame(stub, backed.getStub())
    assertSame(type, backed.getIElementType())
    @Suppress("DEPRECATION")
    assertSame(type, backed.getElementType())
  }

  @Test
  fun rejectsStaleStubVersionWrongElementAndWrongParent() {
    val type = TestStubType()
    val element = element()
    val stub = type.createValidatedStub(element, identity)
    assertThrows(IllegalArgumentException::class.java) { type.validateStub(stub.copy(id = stub.id.copy(stubVersion = 4))) }
    assertThrows(IllegalArgumentException::class.java) {
      type.validateElementBinding(stub, element, identity.copy(frontendRevision = "different"))
    }
    assertThrows(IllegalArgumentException::class.java) {
      type.decode(
        type.serialize(stub).copy(parentId = PsiStubId(identity, ElementId("missing-parent"), 3)),
        element,
      )
    }
  }

  @Test
  fun typedStubParentAndChildRelationshipsAreValidated() {
    val type = TestStubType()
    val parentElement = Element(
      ElementId("parent-class"),
      "class",
      "Parent",
      TextRange(TextOffset(0L), TextOffset(12L)),
    )
    val childElement = Element(
      ElementId("child-class"),
      "class",
      "Child",
      TextRange(TextOffset(2L), TextOffset(7L)),
    )
    val parent = type.createValidatedStub(parentElement, identity)
    val child = type.createValidatedStub(childElement, identity, parent)
    val parentWithChild = parent.copy(children = listOf(child))

    type.validateStub(parentWithChild)
    type.validateStub(child)
    assertSame(parent, child.getParentStub())
    assertEquals(listOf(child.id), parentWithChild.getChildrenStubs().map { it.id })
    assertThrows(IllegalArgumentException::class.java) {
      type.validateStub(parent.copy(children = listOf(child, child)))
    }
  }

  @Test
  fun stubElementTypeRegistryRejectsDuplicateKeysAndSortsTypes() {
    val registry = DefaultPsiStubElementTypeRegistry()
    val first = TestStubType()
    val second = object : PsiStubElementType<TestStub> by TestStubType() {
      override val id = LanguageElementTypeId("kotlin.function.stub")
      override val stubKind = "function"
    }
    registry.register(first)
    registry.register(second)
    assertEquals(listOf("kotlin.class.stub", "kotlin.function.stub"), registry.all("kotlin").map { it.id.value })
    assertSame(first, registry.find("kotlin", first.id))
    assertSame(first, registry.findByKind("kotlin", "class"))
    assertSame(second, registry.findByKind("kotlin", "function"))
    assertEquals(null, registry.findByKind("kotlin", "interface"))
    assertTrue(registry.unregister("kotlin", first.id))
    assertEquals(null, registry.findByKind("kotlin", "class"))
    assertThrows(IllegalStateException::class.java) { registry.register(second) }
  }
}