package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class PsiSmartPointerContractTest {
  @Test
  fun elementResolutionRunsTypeCheckExactlyOnce() = runBlocking {
    val target = element("target")
    val checks = AtomicInteger()
    val anchor = PsiElementAnchor(
      fileIdentity = identity(),
      elementId = target.id,
      expectedRangeStart = 0L,
      expectedRangeEnd = 1L,
      kind = target.kind,
      name = target.name,
    )
    val pointer = DefaultPsiSmartElementPointer(
      anchor = anchor,
      resolver = PsiElementAnchorResolver {
        PsiPointerResolution(target, PsiPointerResolutionStatus.RESOLVED)
      },
      typeCheck = {
        checks.incrementAndGet()
        it
      },
    )

    assertSame(target, pointer.element())
    assertEquals(1, checks.get())
  }

  private fun identity() = LanguageFileIdentity(
    documentId = DocumentId("doc-pointer"),
    documentVersion = DocumentVersion(1L),
    languageId = "test",
    frontendId = FrontendId("test.frontend"),
    frontendRevision = "1",
  )

  private fun element(id: String): PsiElement = object : PsiElement {
    override val id = ElementId(id)
    override val kind = "identifier"
    override val range = TextRange(TextOffset(0L), TextOffset(1L))
    override val name: String? = id
    override val parent: PsiElement? = null
    override val isValid: Boolean = true
    override fun children(pageSize: Int): Sequence<PsiElement> = emptySequence()
    override fun findElementAt(byteOffset: Long): PsiElement? = null
    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
  }
}
