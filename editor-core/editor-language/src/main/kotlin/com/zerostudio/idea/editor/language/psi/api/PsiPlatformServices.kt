package com.zerostudio.idea.editor.language.psi.api

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

fun interface PsiResolveCandidateProvider {
  fun resolve(reference: PsiReference, incompleteCode: Boolean): List<PsiResolveResult>
}

/** Bounded resolver that snapshots and validates provider candidates before exposing them. */
class DefaultPsiResolveHelper(
  private val candidateProvider: PsiResolveCandidateProvider? = null,
) : PsiResolveHelper {
  override fun resolve(request: PsiResolveRequest): PsiResolveOutcome {
    require(request.maxCandidates > 0) { "maxCandidates must be positive" }
    val candidates = when {
      candidateProvider != null ->
        candidateProvider.resolve(request.reference, request.incompleteCode)
      request.reference is PsiPolyVariantReference -> request.reference.multiResolve()
      else -> listOfNotNull(request.reference.resolve()).map(::SnapshotPsiResolveResult)
    }
    val valid = candidates.asSequence()
      .filter { it.isValid && it.element?.isValid == true }
      .distinctBy { result ->
        val element = result.element!!
        val identity = (element as? SnapshotPsiElement)?.snapshotIdentity
          ?: (element as? PsiFile)?.identity
        if (identity != null) Triple(identity, element.id, element.range) else element
      }
      .toList()
    val bounded = valid.take(request.maxCandidates)
    return PsiResolveOutcome(
      results = immutableResolveResults(bounded),
      isComplete = valid.size <= request.maxCandidates,
    )
  }
}

/**
 * Workspace search service over registered immutable PSI files.
 *
 * Registration is explicit: the owner must unregister a file before releasing its structure
 * snapshot. Search traverses lazily paged children, checks coroutine cancellation, applies the
 * supplied file scope and returns a revision-bound continuation token.
 */
class PsiSearchIndexChangedException : IllegalStateException(
  "PSI search index changed while a query was running; retry from the first page",
)

class DefaultPsiSearchService(
  private val referenceService: PsiReferenceService,
  private val textProvider: (PsiFile) -> PsiTextProvider?,
  private val fileSystemItem: (PsiFile) -> PsiFileSystemItem? = { null },
  private val maxVisitedElementsPerSearch: Int = 1_000_000,
) : PsiSearchService, AutoCloseable {
  private data class IndexedFile(
    val file: PsiFile,
    val textProvider: PsiTextProvider?,
    val fileSystemItem: PsiFileSystemItem?,
  )

  private val lifecycleLock = Any()
  private val files = ConcurrentHashMap<com.zerostudio.idea.editor.language.api.LanguageFileIdentity, IndexedFile>()
  private val indexGeneration = AtomicLong(0L)
  @Volatile private var closed = false

  init {
    require(maxVisitedElementsPerSearch > 0)
  }

  fun register(file: PsiFile) {
    require(file.isValid) { "Cannot index an invalid PSI file" }
    val indexed = IndexedFile(file, textProvider(file), fileSystemItem(file))
    synchronized(lifecycleLock) {
      checkOpen()
      check(file.isValid) { "PSI file became invalid while it was being indexed" }
      files[file.identity] = indexed
      indexGeneration.incrementAndGet()
    }
  }

  fun unregister(identity: com.zerostudio.idea.editor.language.api.LanguageFileIdentity): Boolean =
    synchronized(lifecycleLock) {
      checkOpen()
      val removed = files.remove(identity) != null
      if (removed) indexGeneration.incrementAndGet()
      removed
    }

  override suspend fun search(
    request: PsiSearchRequest,
    continuation: String?,
  ): PsiSearchResult {
    checkOpen()
    val coroutineContext = currentCoroutineContext()
    val generation = indexGeneration.get()
    val fingerprint = fingerprint(request, generation)
    val startOffset = continuation?.let { decodeContinuation(it, fingerprint) } ?: 0
    val candidates = ArrayList<PsiElement>()
    val orderedFiles = files.values
      .filter { indexed ->
        request.languageIds.isEmpty() || indexed.file.identity.languageId in request.languageIds
      }
      .sortedWith(
        compareBy<IndexedFile> { it.file.identity.documentId.value }
          .thenBy { it.file.identity.documentVersion.value }
          .thenBy { it.file.identity.languageId }
          .thenBy { it.file.identity.frontendId.value }
          .thenBy { it.file.identity.frontendRevision },
      )

    var visited = 0
    for (indexed in orderedFiles) {
      coroutineContext.ensureActive()
      if (!indexed.file.isValid) continue
      if (request.scope != null) {
        val item = indexed.fileSystemItem
          ?: throw IllegalStateException("A PsiFileScope requires a file-system item resolver")
        if (!request.scope.contains(item)) continue
      }
      check(visited < maxVisitedElementsPerSearch) {
        "PSI search exceeded maxVisitedElementsPerSearch=$maxVisitedElementsPerSearch"
      }
      val traversal = indexed.file.walk(
        options = PsiTraversalOptions(
          maxElements = maxVisitedElementsPerSearch - visited,
          maxDepth = Int.MAX_VALUE,
        ),
      ) { element, _ ->
        coroutineContext.ensureActive()
        visited++
        if (matches(request.query, element, indexed.textProvider)) {
          candidates += element
        }
        true
      }
      check(!traversal.limitReached) {
        "PSI search exceeded maxVisitedElementsPerSearch=$maxVisitedElementsPerSearch"
      }
    }

    if (indexGeneration.get() != generation) throw PsiSearchIndexChangedException()
    require(startOffset <= candidates.size) { "PSI search continuation offset exceeds the result set" }
    val page = candidates.drop(startOffset).take(request.maxResults)
    val nextOffset = startOffset + page.size
    val complete = nextOffset >= candidates.size
    return PsiSearchResult(
      elements = Collections.unmodifiableList(page),
      isComplete = complete,
      continuation = if (complete) null else encodeContinuation(fingerprint, nextOffset),
    )
  }

  override suspend fun findUsages(
    target: PsiElement,
    request: PsiSearchRequest,
    continuation: String?,
  ): PsiSearchResult {
    checkOpen()
    require(target.isValid) { "Cannot search usages of an invalid PSI element" }
    val coroutineContext = currentCoroutineContext()
    val generation = indexGeneration.get()
    val targetIdentity = (target as? SnapshotPsiElement)?.snapshotIdentity
      ?: (target as? PsiFile)?.identity
    val fingerprint = fingerprint(request, generation) +
      ":$targetIdentity:${target.id.value}:${target.range.start.byteOffset}:${target.range.end.byteOffset}"
    val startOffset = continuation?.let { decodeContinuation(it, fingerprint) } ?: 0
    val usages = ArrayList<PsiElement>()
    val orderedFiles = files.values.sortedWith(
      compareBy<IndexedFile> { it.file.identity.documentId.value }
        .thenBy { it.file.identity.documentVersion.value }
        .thenBy { it.file.identity.languageId }
        .thenBy { it.file.identity.frontendId.value }
        .thenBy { it.file.identity.frontendRevision },
    )
    var visited = 0
    for (indexed in orderedFiles) {
      coroutineContext.ensureActive()
      if (request.languageIds.isNotEmpty() &&
        indexed.file.identity.languageId !in request.languageIds
      ) continue
      if (request.scope != null) {
        val item = indexed.fileSystemItem
          ?: throw IllegalStateException("A PsiFileScope requires a file-system item resolver")
        if (!request.scope.contains(item)) continue
      }
      check(visited < maxVisitedElementsPerSearch) {
        "PSI usage search exceeded maxVisitedElementsPerSearch=$maxVisitedElementsPerSearch"
      }
      val traversal = indexed.file.walk(
        options = PsiTraversalOptions(
          maxElements = maxVisitedElementsPerSearch - visited,
          maxDepth = 512,
        ),
      ) { element, _ ->
        coroutineContext.ensureActive()
        visited++
        if (matches(request.query, element, indexed.textProvider)) {
          val references = referenceService.references(element)
          if (references.any { it.isReferenceTo(target) }) usages += element
        }
        true
      }
      check(!traversal.limitReached) {
        "PSI usage search exceeded maxVisitedElementsPerSearch=$maxVisitedElementsPerSearch"
      }
    }
    if (indexGeneration.get() != generation) throw PsiSearchIndexChangedException()
    require(startOffset <= usages.size) { "PSI usage continuation offset exceeds the result set" }
    val page = usages.drop(startOffset).take(request.maxResults)
    val nextOffset = startOffset + page.size
    val complete = nextOffset >= usages.size
    return PsiSearchResult(
      elements = Collections.unmodifiableList(page),
      isComplete = complete,
      continuation = if (complete) null else encodeContinuation(fingerprint, nextOffset),
    )
  }

  override fun close() {
    synchronized(lifecycleLock) {
      if (closed) return
      closed = true
      files.clear()
      indexGeneration.incrementAndGet()
    }
  }

  private fun matches(
    query: PsiSearchQuery,
    element: PsiElement,
    provider: PsiTextProvider?,
  ): Boolean {
    return when (query) {
      is PsiSearchQuery.NameEquals -> {
        val left = element.name ?: return false
        if (query.caseSensitive) left == query.name else left.equals(query.name, ignoreCase = true)
      }
      is PsiSearchQuery.KindIs -> element.kind == query.kind
      is PsiSearchQuery.TextContains -> {
        val source = provider
          ?: throw IllegalStateException("TextContains search requires a PsiTextProvider")
        val value = element.text(source).toString()
        if (query.caseSensitive) value.contains(query.text)
        else value.contains(query.text, ignoreCase = true)
      }
      is PsiSearchQuery.RangeIntersects ->
        element.range.start.byteOffset < query.range.end.byteOffset &&
          query.range.start.byteOffset < element.range.end.byteOffset
    }
  }

  private fun fingerprint(request: PsiSearchRequest, generation: Long): String {
    val query = when (val value = request.query) {
      is PsiSearchQuery.NameEquals -> "name:${value.caseSensitive}:${value.name}"
      is PsiSearchQuery.KindIs -> "kind:${value.kind}"
      is PsiSearchQuery.TextContains -> "text:${value.caseSensitive}:${value.text}"
      is PsiSearchQuery.RangeIntersects ->
        "range:${value.range.start.byteOffset}:${value.range.end.byteOffset}"
    }
    val material = listOf(
      request.languageIds.sorted().joinToString(","),
      query,
      request.maxResults.toString(),
      generation.toString(),
      request.scope?.let { System.identityHashCode(it).toString() } ?: "all-files",
    ).joinToString("|")
    return MessageDigest.getInstance("SHA-256")
      .digest(material.toByteArray(StandardCharsets.UTF_8))
      .joinToString("") { "%02x".format(it) }
  }

  private fun encodeContinuation(fingerprint: String, offset: Int): String =
    Base64.getUrlEncoder().withoutPadding()
      .encodeToString("$fingerprint:$offset".toByteArray(StandardCharsets.UTF_8))

  private fun decodeContinuation(token: String, expectedFingerprint: String): Int {
    require(token.isNotBlank()) { "Search continuation token must not be blank" }
    val decoded = try {
      String(Base64.getUrlDecoder().decode(token), StandardCharsets.UTF_8)
    } catch (error: IllegalArgumentException) {
      throw IllegalArgumentException("Malformed PSI search continuation token", error)
    }
    val separator = decoded.lastIndexOf(':')
    require(separator > 0 && decoded.substring(0, separator) == expectedFingerprint) {
      "PSI search continuation token belongs to a different query"
    }
    val offset = decoded.substring(separator + 1).toIntOrNull()
      ?: throw IllegalArgumentException("Malformed PSI search continuation offset")
    require(offset >= 0)
    return offset
  }

  private fun checkOpen() {
    check(!closed) { "PSI search service is closed" }
  }
}
