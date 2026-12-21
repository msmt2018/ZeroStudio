package com.zerostudio.idea.editor.language.psi.stubs

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.psi.api.PsiElementVisitor
import com.zerostudio.idea.editor.language.psi.api.PsiFile
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PsiDocumentStubLifecycleTest {
  private class TestFile(
    override val identity: LanguageFileIdentity,
  ) : PsiFile {
    override val id = ElementId("file-root")
    override val kind = "file"
    override val range = TextRange(TextOffset(0L), TextOffset(10L))
    override val name: String? = "LifecycleFile"
    override val parent: com.zerostudio.idea.editor.language.psi.api.PsiElement? = null
    override val isValid = true
    override val isComplete = true
    override val snapshot: LanguageStructureSnapshot
      get() = error("Stub lifecycle must not retain or inspect the parser snapshot")
    override fun children(pageSize: Int) = emptySequence<com.zerostudio.idea.editor.language.psi.api.PsiElement>()
    override fun findElementAt(byteOffset: Long) = null
    override fun accept(visitor: PsiElementVisitor) = visitor.visitFile(this)
    override fun text(textProvider: com.zerostudio.idea.editor.language.psi.api.PsiTextProvider) =
      textProvider.read(range)
  }

  @Test
  fun documentCommitAndInvalidationUpdateBothLiveAndDurableStubIndex() = runBlocking {
    val identity = LanguageFileIdentity(
      DocumentId("stub-lifecycle-doc"),
      DocumentVersion(8L),
      "kotlin",
      FrontendId("kotlin.frontend"),
      "revision-8",
    )
    val directory = Files.createTempDirectory("psi-stub-lifecycle")
    try {
      val index = DefaultPsiStubIndex()
      val store = FilePsiStubPersistenceStore(directory)
      val coordinator = PsiStubIndexCoordinator(index, store)
      val lifecycle = DefaultPsiDocumentStubLifecycle(
        treeFactory = PsiStubTreeFactory { file ->
          val root = com.zerostudio.idea.editor.language.psi.api.PsiStubId(
            file.identity,
            file.id,
            5,
          )
          PsiStubTree(
            file.identity,
            5,
            listOf(
              com.zerostudio.idea.editor.language.psi.api.PsiStubRecord(
                root,
                null,
                file.kind,
                file.name,
                file.name,
              ),
            ),
          )
        },
        coordinator = coordinator,
      )

      lifecycle.onCommitted(TestFile(identity))
      assertEquals("LifecycleFile", index.findByName("kotlin", "LifecycleFile", 10).single().name)
      assertEquals("LifecycleFile", store.load(identity, 5)?.root?.name)

      lifecycle.onInvalidated(identity)
      assertNull(index.findByName("kotlin", "LifecycleFile", 10).firstOrNull())
      assertNull(store.load(identity, 5))
    } finally {
      directory.toFile().deleteRecursively()
    }
  }

  @Test
  fun mismatchedStubIdentityIsRejectedBeforeIndexMutation() = runBlocking {
    val identity = LanguageFileIdentity(
      DocumentId("stub-lifecycle-mismatch"),
      DocumentVersion(1L),
      "kotlin",
      FrontendId("kotlin.frontend"),
      "revision-1",
    )
    val other = identity.copy(documentId = DocumentId("other"))
    val directory = Files.createTempDirectory("psi-stub-mismatch")
    try {
      val index = DefaultPsiStubIndex()
      val lifecycle = DefaultPsiDocumentStubLifecycle(
        treeFactory = PsiStubTreeFactory {
          val id = com.zerostudio.idea.editor.language.psi.api.PsiStubId(other, ElementId("root"), 1)
          PsiStubTree(
            other,
            1,
            listOf(
              com.zerostudio.idea.editor.language.psi.api.PsiStubRecord(
                id,
                null,
                "file",
                "wrong",
                "wrong",
              ),
            ),
          )
        },
        coordinator = PsiStubIndexCoordinator(index, FilePsiStubPersistenceStore(directory)),
      )

      org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
        runBlocking { lifecycle.onCommitted(TestFile(identity)) }
      }
      assertEquals(0, index.fileCount())
    } finally {
      directory.toFile().deleteRecursively()
    }
  }
}
