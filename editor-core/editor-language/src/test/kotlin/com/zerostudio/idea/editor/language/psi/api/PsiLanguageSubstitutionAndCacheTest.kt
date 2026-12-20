package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import com.zerostudio.idea.editor.api.language.LanguageId
import com.zerostudio.idea.editor.api.model.DocumentId
import com.zerostudio.idea.editor.api.model.DocumentVersion
import com.zerostudio.idea.editor.api.model.TextOffset
import com.zerostudio.idea.editor.api.model.TextRange
import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFileIdentity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class PsiLanguageSubstitutionAndCacheTest {
  @Test
  fun fileContextProviderCapturesWorkspaceProjectAndFileMetadata() = runBlocking {
    val file = context().file
    val provider = DefaultPsiFileContextProvider(
      workspaceId = "workspace-context",
      projectIds = PsiProjectIdResolver { "project-context" },
      attributes = PsiFileContextAttributesProvider { mapOf("source" to "test") },
    )

    val result = provider.contextFor(file)

    assertEquals("workspace-context", result.workspaceId)
    assertEquals("project-context", result.projectId)
    assertEquals(file.metadata.id, result.fileId)
    assertEquals(file.path, result.path)
    assertEquals("test", result.attributes["source"])
  }

  @Test
  fun languageSubstitutionUsesPriorityAndStableRegistrationOrder() = runBlocking {
    val service = DefaultPsiLanguageSubstitutionService()
    val base = language("plain")
    val lower = language("lower")
    val first = language("first")
    val second = language("second")
    val context = context()

    val lowHandle = service.register(substitutor("low", 1) { lower })
    val firstHandle = service.register(substitutor("first", 10) { first })
    val secondHandle = service.register(substitutor("second", 10) { second })

    assertEquals("first", service.substitute(context, base)?.language?.id?.value)

    firstHandle.close()
    assertEquals("second", service.substitute(context, base)?.language?.id?.value)

    secondHandle.close()
    assertEquals("lower", service.substitute(context, base)?.language?.id?.value)

    lowHandle.close()
    assertNull(service.substitute(context, base))
  }

  @Test
  fun languageSubstitutionIsolatesProviderFailure() = runBlocking {
    val service = DefaultPsiLanguageSubstitutionService()
    service.register(object : PsiLanguageSubstitutor {
      override val id = "broken"
      override val priority = 100
      override suspend fun substitute(
        context: PsiFileContext,
        baseLanguage: LanguageDescriptor,
      ): LanguageDescriptor? {
        error("provider failure")
      }
    })
    service.register(substitutor("fallback", 0) { language("fallback") })

    assertEquals(
      "fallback",
      service.substitute(context(), language("plain"))?.language?.id?.value,
    )
  }

  @Test
  fun qualifiedNameSegmentsPreserveCustomSeparatorAndEnvelope() {
    val segments = PsiQualifiedNameSegments(
      segments = listOf(
        PsiQualifiedNameSegment("com", TextRange(TextOffset(0), TextOffset(3))),
        PsiQualifiedNameSegment("sample", TextRange(TextOffset(5), TextOffset(11))),
        PsiQualifiedNameSegment("Thing", TextRange(TextOffset(13), TextOffset(18))),
      ),
      separator = "::",
    )

    assertEquals("com::sample::Thing", segments.qualifiedName)
    assertEquals(0L, segments.rangeInElement.start.byteOffset)
    assertEquals(18L, segments.rangeInElement.end.byteOffset)
  }

  @Test
  fun cacheReusesValuesAndInvalidatesByDocument() = runBlocking {
    val cache = DefaultPsiCache(maxEntries = 4)
    val key = PsiCacheKey("symbols", identity(), modificationCount = 0L)
    var computations = 0

    val first = cache.getOrCompute(key) { computations++; Any() }
    val second = cache.getOrCompute(key) { computations++; Any() }

    assertSame(first, second)
    assertEquals(1, computations)

    cache.invalidate(key.documentId)
    assertNull(cache.get<Any>(key))
    val third = cache.getOrCompute(key) { computations++; Any() }

    assertEquals(2, computations)
    assertSame(third, cache.get<Any>(key))
    cache.close()
  }

  @Test
  fun cacheRejectsAValueComputedAcrossInvalidation() = runBlocking {
    val cache = DefaultPsiCache()
    val key = PsiCacheKey("symbols", identity(), modificationCount = 0L)

    assertThrows(PsiCacheInvalidatedException::class.java) {
      runBlocking {
        cache.getOrCompute(key) {
          cache.invalidate(key.documentId)
          "stale"
        }
      }
    }
    assertNull(cache.get<String>(key))
    cache.close()
  }

  @Test
  fun cacheEvictsLeastRecentlyUsedEntries() = runBlocking {
    val cache = DefaultPsiCache(maxEntries = 2)
    val first = PsiCacheKey("one", identity(), 0L)
    val second = PsiCacheKey("two", identity(), 0L)
    val third = PsiCacheKey("three", identity(), 0L)

    cache.getOrCompute(first) { "first" }
    cache.getOrCompute(second) { "second" }
    assertEquals("first", cache.get<String>(first))
    cache.getOrCompute(third) { "third" }

    assertEquals("first", cache.get<String>(first))
    assertNull(cache.get<String>(second))
    assertEquals("third", cache.get<String>(third))
    cache.close()
  }

  private fun identity(): LanguageFileIdentity = LanguageFileIdentity(
    documentId = DocumentId("doc-1"),
    documentVersion = DocumentVersion(7L),
    languageId = "kotlin",
    frontendId = FrontendId("test.frontend"),
    frontendRevision = "1",
  )

  private fun language(id: String): LanguageDescriptor =
    LanguageDescriptor(LanguageId(id), id)

  private fun substitutor(
    id: String,
    priority: Int,
    result: () -> LanguageDescriptor,
  ): PsiLanguageSubstitutor = object : PsiLanguageSubstitutor {
    override val id: String = id
    override val priority: Int = priority

    override suspend fun substitute(
      context: PsiFileContext,
      baseLanguage: LanguageDescriptor,
    ): LanguageDescriptor = result()
  }

  private fun context(): PsiFileContext {
    val file = object : PsiSourceFile {
      override val metadata = PsiFileMetadata(
        id = PsiFileId("file-1"),
        name = "sample.txt",
        path = "/workspace/sample.txt",
        isDirectory = false,
        isWritable = true,
        contentRevision = "revision-1",
      )
      override val parent: PsiDirectory? = null
      override suspend fun openLanguageFile(): com.zerostudio.idea.editor.language.api.LanguageFile {
        error("Not needed by this test")
      }
    }
    return PsiFileContext(
      workspaceId = "workspace-1",
      projectId = "project-1",
      file = file,
      path = file.path,
      contentRevision = file.metadata.contentRevision,
    )
  }
}
