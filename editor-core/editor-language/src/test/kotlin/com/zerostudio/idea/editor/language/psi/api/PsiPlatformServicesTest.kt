package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.ElementId
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PsiPlatformServicesTest {
  private class Element(
    override val id: ElementId,
    override val kind: String,
    override val name: String?,
    override val range: TextRange,
    override val parent: PsiElement? = null,
    private val descendants: List<PsiElement> = emptyList(),
  ) : PsiElement {
    override val isValid = true
    override fun children(pageSize: Int): Sequence<PsiElement> {
      require(pageSize > 0)
      return descendants.asSequence()
    }
    override fun findElementAt(byteOffset: Long): PsiElement? =
      descendants.firstOrNull { byteOffset >= it.range.start.byteOffset && byteOffset < it.range.end.byteOffset }
        ?: takeIf { byteOffset >= range.start.byteOffset && byteOffset < range.end.byteOffset }
    override fun accept(visitor: PsiElementVisitor) = visitor.visitElement(this)
    override fun text(textProvider: PsiTextProvider): CharSequence = textProvider.read(range)
  }

  private fun range(start: Long, end: Long) = TextRange(TextOffset(start), TextOffset(end))

  private fun identity() = LanguageFileIdentity(
    DocumentId("platform-search"),
    DocumentVersion(3L),
    "kotlin",
    FrontendId("platform.frontend"),
    "r3",
  )

  private class File(
    override val identity: LanguageFileIdentity,
    private val root: PsiElement,
  ) : PsiFile {
    override val id get() = root.id
    override val kind get() = root.kind
    override val range get() = root.range
    override val name get() = root.name
    override val parent: PsiElement? = null
    override val isValid = true
    override val isComplete = true
    override val snapshot: com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
      get() = error("Not used by search tests")
    override fun children(pageSize: Int) = root.children(pageSize)
    override fun findElementAt(byteOffset: Long) = root.findElementAt(byteOffset)
    override fun accept(visitor: PsiElementVisitor) = visitor.visitFile(this)
    override fun text(textProvider: PsiTextProvider) = root.text(textProvider)
  }

  @Test
  fun resolverBoundsCandidatesAndPreservesCompleteness() {
    val target = Element(ElementId("target"), "class", "Target", range(0, 5))
    val referenceElement = Element(ElementId("ref"), "reference", "Target", range(5, 11))
    val reference = object : PsiPolyVariantReference {
      override val element = referenceElement
      override val rangeInElement = range(0, 6)
      override val canonicalText = "Target"
      override val isSoft = false
      override fun multiResolve() = listOf(
        SnapshotPsiResolveResult(target),
        SnapshotPsiResolveResult(target),
      )
    }
    val helper = DefaultPsiResolveHelper()
    val outcome = helper.resolve(PsiResolveRequest(reference, maxCandidates = 1))

    assertEquals(1, outcome.results.size)
    assertTrue(outcome.isComplete)
    assertTrue(helper.isReferenceTo(reference, target))
  }

  @Test
  fun searchPaginatesAndRejectsContinuationForAnotherQuery() = kotlinx.coroutines.runBlocking {
    val first = Element(ElementId("first"), "class", "Alpha", range(0, 5))
    val second = Element(ElementId("second"), "class", "Beta", range(5, 9))
    val root = Element(ElementId("root"), "file", null, range(0, 9), descendants = listOf(first, second))
    val file = File(identity(), root)
    val service = DefaultPsiSearchService(
      referenceService = DefaultPsiReferenceService(DefaultPsiReferenceRegistrar()),
      textProvider = { null },
    )
    service.register(file)
    val request = PsiSearchRequest(query = PsiSearchQuery.KindIs("class"), maxResults = 1)

    val page1 = service.search(request)
    val page2 = service.search(request, page1.continuation)

    assertEquals(listOf("first"), page1.elements.map { it.id.value })
    assertEquals(listOf("second"), page2.elements.map { it.id.value })
    assertTrue(page1.continuation != null)
    assertTrue(page2.isComplete)
    assertThrows(IllegalArgumentException::class.java) {
      kotlinx.coroutines.runBlocking {
        service.search(request.copy(query = PsiSearchQuery.KindIs("file")), page1.continuation)
      }
    }
    service.close()
    assertThrows(IllegalStateException::class.java) {
      kotlinx.coroutines.runBlocking { service.search(request) }
    }
  }

  @Test
  fun textSearchRequiresExplicitTextProvider() = kotlinx.coroutines.runBlocking {
    val element = Element(ElementId("name"), "identifier", "item", range(0, 4))
    val file = File(identity(), Element(ElementId("root"), "file", null, range(0, 4), descendants = listOf(element)))
    val service = DefaultPsiSearchService(
      referenceService = DefaultPsiReferenceService(DefaultPsiReferenceRegistrar()),
      textProvider = { null },
    )
    service.register(file)
    assertThrows(IllegalStateException::class.java) {
      kotlinx.coroutines.runBlocking {
        service.search(PsiSearchRequest(query = PsiSearchQuery.TextContains("item")))
      }
    }
    service.close()
  }
  @Test
  fun findUsagesPaginatesAndAppliesTheRequestedElementPredicate() = kotlinx.coroutines.runBlocking {
    val target = Element(ElementId("usage-target"), "class", "Target", range(0, 6))
    val first = Element(ElementId("usage-first"), "reference", "Target", range(0, 6))
    val second = Element(ElementId("usage-second"), "reference", "Target", range(6, 12))
    val firstReference = object : PsiReference {
      override val element: PsiElement = first
      override val rangeInElement = range(0, 6)
      override val canonicalText = "Target"
      override val isSoft = false
      override fun resolve(): PsiElement = target
    }
    val secondReference = object : PsiReference {
      override val element: PsiElement = second
      override val rangeInElement = range(0, 6)
      override val canonicalText = "Target"
      override val isSoft = false
      override fun resolve(): PsiElement = target
    }
    val registrar = DefaultPsiReferenceRegistrar()
    registrar.register(
      PsiReferenceProviderRegistration(
        id = "test.references",
        pattern = PsiElementPattern { _, _ -> true },
        provider = object : PsiReferenceProvider<PsiElement> {
          override fun references(
            element: PsiElement,
            context: PsiReferenceContext,
          ): List<PsiReference> = when (element.id) {
            first.id -> listOf(firstReference)
            second.id -> listOf(secondReference)
            else -> emptyList()
          }
        },
      ),
    )
    val service = DefaultPsiSearchService(
      referenceService = DefaultPsiReferenceService(registrar),
      textProvider = { null },
    )
    val root = Element(
      ElementId("usage-root"),
      "file",
      null,
      range(0, 12),
      descendants = listOf(first, second),
    )
    service.register(File(identity(), root))
    val request = PsiSearchRequest(
      query = PsiSearchQuery.KindIs("reference"),
      maxResults = 1,
    )

    val page1 = service.findUsages(target, request)
    val page2 = service.findUsages(target, request, page1.continuation)

    assertEquals(listOf("usage-first"), page1.elements.map { it.id.value })
    assertEquals(listOf("usage-second"), page2.elements.map { it.id.value })
    assertTrue(page1.continuation != null)
    assertTrue(page2.isComplete)
    service.close()
  }

  @Test
  fun searchContinuationIsInvalidatedWhenTheRegisteredFileSetChanges() = kotlinx.coroutines.runBlocking {
    val first = Element(ElementId("generation-first"), "class", "Alpha", range(0, 5))
    val second = Element(ElementId("generation-second"), "class", "Beta", range(5, 9))
    val root = Element(
      ElementId("generation-root"),
      "file",
      null,
      range(0, 9),
      descendants = listOf(first, second),
    )
    val service = DefaultPsiSearchService(
      referenceService = DefaultPsiReferenceService(DefaultPsiReferenceRegistrar()),
      textProvider = { null },
    )
    service.register(File(identity(), root))
    val request = PsiSearchRequest(query = PsiSearchQuery.KindIs("class"), maxResults = 1)
    val firstPage = service.search(request)
    val otherRoot = Element(ElementId("other-root"), "file", null, range(0, 0))
    service.register(
      File(
        identity().copy(documentId = DocumentId("platform-search-other")),
        otherRoot,
      ),
    )

    assertThrows(PsiSearchIndexChangedException::class.java) {
      kotlinx.coroutines.runBlocking { service.search(request, firstPage.continuation) }
    }
    service.close()
  }

  @Test
  fun contributorRegistrationRollsBackAndCloseIsIdempotent() {
    val registrar = DefaultPsiReferenceRegistrar()
    val registration = PsiReferenceProviderRegistration(
      id = "contributor.provider",
      pattern = PsiElementPattern<PsiElement> { _, _ -> true },
      provider = object : PsiReferenceProvider<PsiElement> {
        override fun references(
          element: PsiElement,
          context: PsiReferenceContext,
        ): List<PsiReference> = emptyList()
      },
    )
    assertThrows(IllegalStateException::class.java) {
      PsiReferenceContributorRegistration(
        registrar,
        "failing-contributor",
        PsiReferenceContributor { target ->
          target.register(registration)
          error("contributor initialization failed")
        },
      )
    }
    assertTrue(registrar.registrations().isEmpty())

    val handle = PsiReferenceContributorRegistration(
      registrar,
      "stable-contributor",
      PsiReferenceContributor { target -> target.register(registration) },
    )
    assertEquals(1, registrar.registrations().size)
    handle.close()
    handle.close()
    assertTrue(registrar.registrations().isEmpty())
  }

}
