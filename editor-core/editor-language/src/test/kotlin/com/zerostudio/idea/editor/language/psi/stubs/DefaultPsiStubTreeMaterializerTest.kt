package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.psi.api.DefaultPsiStubElementTypeRegistry
import com.zerostudio.idea.editor.language.psi.api.PsiElement
import com.zerostudio.idea.editor.language.psi.api.PsiElementVisitor
import com.zerostudio.idea.editor.language.psi.api.PsiStub
import com.zerostudio.idea.editor.language.psi.api.PsiStubElementType
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import com.zerostudio.idea.editor.language.psi.api.PsiTextProvider
import com.zerostudio.idea.editor.language.tree.LanguageElementShape
import com.zerostudio.idea.editor.language.tree.LanguageElementTypeId
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiStubTreeMaterializerTest {
  private class Element(
    override val id: ElementId,
    override val kind: String,
    override val name: String,
  ) : PsiElement {
    override val range = TextRange(TextOffset(0), TextOffset(10))
    override val parent: PsiElement? = null
    override val isValid = true
    override fun children(pageSize: Int): Sequence<PsiElement> = emptySequence()
    override fun findElementAt(byteOffset: Long): PsiElement? = null
    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
  }

  private data class Stub(
    override val id: PsiStubId,
    override val elementTypeId: LanguageElementTypeId,
    override val parentId: PsiStubId?,
    private val psi: PsiElement,
    private val parent: PsiStub?,
  ) : PsiStub {
    override fun getParentStub(): PsiStub? = parent
    override fun getChildrenStubs(): List<PsiStub> = emptyList()
    override fun getPsi(): PsiElement = psi
  }

  private class Type(
    override val id: LanguageElementTypeId,
    override val stubKind: String,
  ) : PsiStubElementType<Stub> {
    override val languageId = "kotlin"
    override val debugName = stubKind
    override val shape = LanguageElementShape.COMPOSITE
    override val stubVersion = 4

    override fun createStub(element: PsiElement, fileIdentity: LanguageFileIdentity, parent: PsiStub?) =
      Stub(PsiStubId(fileIdentity, element.id, stubVersion), id, parent?.id, element, parent)

    override fun serialize(stub: Stub) =
      PsiStubRecord(stub.id, stub.parentId, stubKind, stub.getPsi().name, stub.getPsi().name)

    override fun deserialize(record: PsiStubRecord, parent: PsiStub?, psi: PsiElement) =
      Stub(record.id, id, parent?.id, psi, parent)
  }

  private val identity = LanguageFileIdentity(
    DocumentId("materialize-doc"),
    DocumentVersion(7),
    "kotlin",
    FrontendId("kotlin.frontend"),
    "r7",
  )

  private val rootId = PsiStubId(identity, ElementId("root"), 4)
  private val childId = PsiStubId(identity, ElementId("child"), 4)
  private val tree = PsiStubTree(
    identity,
    4,
    listOf(
      PsiStubRecord(rootId, null, "file", "sample.kt", "sample.kt"),
      PsiStubRecord(childId, rootId, "class", "Sample", "Sample"),
    ),
  )

  private fun registry() = DefaultPsiStubElementTypeRegistry().apply {
    register(Type(LanguageElementTypeId("kotlin.file"), "file"))
    register(Type(LanguageElementTypeId("kotlin.class"), "class"))
  }

  @Test
  fun materializesTypedStubsParentFirstWithoutTraversingPsiChildren() = runBlocking {
    val root = Element(ElementId("root"), "file", "sample.kt")
    val child = Element(ElementId("child"), "class", "Sample")
    val resolved = mapOf(rootId to root, childId to child)
    val result = DefaultPsiStubTreeMaterializer(registry()).materialize(tree) { resolved[it.id] }

    assertEquals(2, result.size)
    assertSame(root, result.getValue(rootId).getPsi())
    assertSame(result.getValue(rootId), result.getValue(childId).getParentStub())
  }

  @Test
  fun materializesValidTreeEvenWhenSerializedRecordsAreNotParentFirst() = runBlocking {
    val reordered = PsiStubTree(
      identity,
      4,
      listOf(
        PsiStubRecord(childId, rootId, "class", "Sample", "Sample"),
        PsiStubRecord(rootId, null, "file", "sample.kt", "sample.kt"),
      ),
    )
    val root = Element(ElementId("root"), "file", "sample.kt")
    val child = Element(ElementId("child"), "class", "Sample")
    val result = DefaultPsiStubTreeMaterializer(registry()).materialize(reordered) {
      if (it.id == rootId) root else child
    }

    assertSame(result.getValue(rootId), result.getValue(childId).getParentStub())
  }

  @Test
  fun rejectsMissingTypeAndUnresolvableElementInsteadOfReturningPartialTree() = runBlocking {
    val onlyFileType = DefaultPsiStubElementTypeRegistry().apply {
      register(Type(LanguageElementTypeId("kotlin.file"), "file"))
    }
    val root = Element(ElementId("root"), "file", "sample.kt")
    assertThrows(IllegalStateException::class.java) {
      runBlocking {
        DefaultPsiStubTreeMaterializer(onlyFileType).materialize(tree) {
          if (it.id == rootId) root else null
        }
      }
    }
    assertThrows(IllegalStateException::class.java) {
      runBlocking { DefaultPsiStubTreeMaterializer(registry()).materialize(tree) { null } }
    }
  }

  @Test
  fun propagatesCancellationBeforePublishingMaterializedMap() = runBlocking {
    val cancelled = Job().apply { cancel() }
    assertThrows(kotlinx.coroutines.CancellationException::class.java) {
      runBlocking {
        withContext(cancelled) {
          DefaultPsiStubTreeMaterializer(registry()).materialize(tree) { null }
        }
      }
    }
  }
}
