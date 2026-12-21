package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementCategory
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.ElementPage
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageElement
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.psi.api.DefaultPsiStubElementTypeRegistry
import com.zerostudio.idea.editor.language.psi.api.PsiElement
import com.zerostudio.idea.editor.language.psi.api.PsiStub
import com.zerostudio.idea.editor.language.psi.api.PsiStubElementType
import com.zerostudio.idea.editor.language.psi.api.PsiStubId
import com.zerostudio.idea.editor.language.psi.api.PsiStubRecord
import com.zerostudio.idea.editor.language.psi.api.asPsiFile
import com.zerostudio.idea.editor.language.tree.LanguageElementShape
import com.zerostudio.idea.editor.language.tree.LanguageElementTypeId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultPsiStubTreeBuilderTest {
  private class TestStub(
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

  private class TestType(
    override val id: LanguageElementTypeId,
    override val stubKind: String,
    override val shape: LanguageElementShape,
  ) : PsiStubElementType<TestStub> {
    override val languageId = "kotlin"
    override val debugName = "Stub " + stubKind
    override val stubVersion = 9

    override fun createStub(
      element: PsiElement,
      fileIdentity: LanguageFileIdentity,
      parent: PsiStub?,
    ): TestStub = TestStub(
      id = PsiStubId(fileIdentity, element.id, stubVersion),
      elementTypeId = id,
      parentId = parent?.id,
      psi = element,
      parent = parent,
    )

    override fun serialize(stub: TestStub): PsiStubRecord = PsiStubRecord(
      id = stub.id,
      parentId = stub.parentId,
      kind = stubKind,
      name = stub.getPsi().name,
      qualifiedName = stub.getPsi().name,
    )

    override fun deserialize(
      record: PsiStubRecord,
      parent: PsiStub?,
      psi: PsiElement,
    ): TestStub = TestStub(record.id, id, parent?.id, psi, parent)
  }

  private class TestSnapshot(
    override val identity: LanguageFileIdentity,
    private val elements: Map<ElementId, LanguageElement>,
  ) : LanguageStructureSnapshot {
    override val rootId = ElementId("file-root")
    override val isComplete = true
    var closeCount = 0
      private set

    override fun find(id: ElementId): LanguageElement? = elements[id]

    override fun children(parentId: ElementId, offset: Long, limit: Int): ElementPage {
      require(limit > 0)
      val parent = requireNotNull(elements[parentId])
      val start = offset.toInt()
      require(start >= 0)
      val selectedIds = parent.childIds.drop(start).take(limit)
      val selected = selectedIds.map { requireNotNull(elements[it]) }
      val next = if (start + selected.size < parent.childIds.size) {
        (start + selected.size).toLong()
      } else {
        null
      }
      return ElementPage(parentId, offset, selected, next, next == null)
    }

    override fun close() {
      closeCount++
    }
  }

  private val identity = LanguageFileIdentity(
    DocumentId("stub-builder-doc"),
    DocumentVersion(11L),
    "kotlin",
    FrontendId("kotlin.frontend"),
    "revision-11",
  )

  private fun range(start: Long, end: Long) =
    TextRange(TextOffset(start), TextOffset(end))

  private fun snapshot(): TestSnapshot {
    val root = LanguageElement(
      id = ElementId("file-root"),
      kind = com.zerostudio.idea.editor.language.api.ElementKindId("file"),
      category = ElementCategory.FILE,
      range = range(0, 20),
      name = "sample.kt",
      childIds = listOf(ElementId("outer-class")),
    )
    val outer = LanguageElement(
      id = ElementId("outer-class"),
      kind = com.zerostudio.idea.editor.language.api.ElementKindId("class"),
      category = ElementCategory.DECLARATION,
      range = range(0, 20),
      name = "Outer",
      parentId = root.id,
      childIds = listOf(ElementId("inner-class")),
    )
    val inner = LanguageElement(
      id = ElementId("inner-class"),
      kind = com.zerostudio.idea.editor.language.api.ElementKindId("class"),
      category = ElementCategory.DECLARATION,
      range = range(5, 15),
      name = "Inner",
      parentId = outer.id,
    )
    return TestSnapshot(identity, listOf(root, outer, inner).associateBy { it.id })
  }

  private fun registry(): DefaultPsiStubElementTypeRegistry =
    DefaultPsiStubElementTypeRegistry().apply {
      register(TestType(LanguageElementTypeId("kotlin.file.stub"), "file", LanguageElementShape.FILE))
      register(TestType(LanguageElementTypeId("kotlin.class.stub"), "class", LanguageElementShape.COMPOSITE))
    }

  @Test
  fun buildsPagedTreeWithNearestStubParentAndPreservesBorrowedSnapshot() = runBlocking {
    val snapshot = snapshot()
    val builder = DefaultPsiStubTreeBuilder(registry(), 9, pageSize = 1, maxRecords = 10, maxVisitedElements = 10)
    val tree = builder.create(snapshot.asPsiFile())

    assertNotNull(tree)
    assertEquals(3, tree!!.records.size)
    assertNull(tree.records.first().parentId)
    assertEquals(tree.records[0].id, tree.records[1].parentId)
    assertEquals(tree.records[1].id, tree.records[2].parentId)
    assertEquals(0, snapshot.closeCount)
  }

  @Test
  fun rejectsRecordAndTraversalBudgetsInsteadOfReturningPartialTree() = runBlocking {
    val file = snapshot().asPsiFile()
    val recordLimited = DefaultPsiStubTreeBuilder(registry(), 9, pageSize = 1, maxRecords = 2)
    assertThrows(PsiStubBuildLimitExceeded::class.java) {
      runBlocking { recordLimited.create(file) }
    }
    val traversalLimited = DefaultPsiStubTreeBuilder(registry(), 9, maxVisitedElements = 2)
    assertThrows(PsiStubBuildLimitExceeded::class.java) {
      runBlocking { traversalLimited.create(file) }
    }
  }

  @Test
  fun returnsNullWhenNoFileStubTypeIsRegistered() = runBlocking {
    val onlyClass = DefaultPsiStubElementTypeRegistry().apply {
      register(TestType(LanguageElementTypeId("kotlin.class.stub"), "class", LanguageElementShape.COMPOSITE))
    }
    assertNull(DefaultPsiStubTreeBuilder(onlyClass, 9).create(snapshot().asPsiFile()))
  }

  @Test
  fun rejectsMismatchedTreeVersionAndHonorsCancellation() = runBlocking {
    val file = snapshot().asPsiFile()
    assertThrows(IllegalArgumentException::class.java) {
      runBlocking { DefaultPsiStubTreeBuilder(registry(), 10).create(file) }
    }
    val cancelled = kotlinx.coroutines.Job().apply { cancel() }
    assertThrows(kotlinx.coroutines.CancellationException::class.java) {
      kotlinx.coroutines.runBlocking {
        kotlinx.coroutines.withContext(cancelled) {
          DefaultPsiStubTreeBuilder(registry(), 9).create(file)
        }
      }
    }
  }
}
