package com.zerostudio.idea.editor.language.psi.api

import com.zerostudio.idea.editor.language.api.LanguageFileIdentity

/** Container for one or more source directories that contribute to a logical package. */
interface PsiDirectoryContainer {
  val directories: List<PsiDirectory>
  suspend fun files(
    scope: PsiFileScope? = null,
    pageSize: Int = PsiDirectory.DEFAULT_PAGE_SIZE,
    maxFiles: Int = 10_000,
  ): List<PsiSourceFile>
}

data class PsiPackageId(
  val languageId: String,
  val qualifiedName: String,
) {
  init {
    require(languageId.isNotBlank())
    require(qualifiedName.isNotBlank())
  }
}

/** Language-neutral package descriptor; package hierarchy is supplied by a language adapter. */
interface PsiPackage {
  val id: PsiPackageId
  val name: String
  val qualifiedName: String
  val parentPackage: PsiPackage?
  val directories: PsiDirectoryContainer
  val subPackages: List<PsiPackage>
}

interface PsiPackageManager {
  suspend fun findPackage(languageId: String, qualifiedName: String): PsiPackage?
  suspend fun findPackages(languageId: String, directory: PsiDirectory): List<PsiPackage>
  suspend fun allPackages(languageId: String, scope: PsiFileScope? = null): Sequence<PsiPackage>
}

/** Stable index identity independent from transient PSI facade instances. */
data class PsiSearchElementId(
  val fileIdentity: LanguageFileIdentity,
  val elementId: com.zerostudio.idea.editor.language.api.ElementId,
)

data class PsiSearchRequest(
  val languageIds: Set<String> = emptySet(),
  val scope: PsiFileScope? = null,
  val query: PsiSearchQuery,
  val maxResults: Int = 10_000,
) {
  init {
    require(languageIds.none { it.isBlank() })
    require(maxResults > 0)
  }
}

sealed interface PsiSearchQuery {
  data class NameEquals(val name: String, val caseSensitive: Boolean = true) : PsiSearchQuery {
    init { require(name.isNotEmpty()) }
  }
  data class KindIs(val kind: String) : PsiSearchQuery {
    init { require(kind.isNotBlank()) }
  }
  data class TextContains(val text: String, val caseSensitive: Boolean = true) : PsiSearchQuery {
    init { require(text.isNotEmpty()) }
  }
  data class RangeIntersects(val range: com.zerostudio.idea.editor.api.model.TextRange) : PsiSearchQuery
}

data class PsiSearchResult(
  val elements: List<PsiElement>,
  val isComplete: Boolean,
  val continuation: String? = null,
) {
  init {
    require(isComplete == (continuation == null)) {
      "A complete search result must not expose a continuation, and an incomplete result must expose one"
    }
    require(continuation == null || continuation.isNotBlank()) {
      "Search continuation token must not be blank"
    }
  }
}

/** Search provider owns indexing and query semantics; no IntelliJ SearchScope dependency leaks. */
interface PsiSearchService {
  suspend fun search(request: PsiSearchRequest, continuation: String? = null): PsiSearchResult
  suspend fun findUsages(
    target: PsiElement,
    request: PsiSearchRequest,
    continuation: String? = null,
  ): PsiSearchResult
}
