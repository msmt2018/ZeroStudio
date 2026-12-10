package com.zerostudio.idea.editor.analysis.symbol

import com.zerostudio.idea.editor.api.language.DocumentSymbol
import com.zerostudio.idea.editor.api.language.DocumentSymbolProvider
import com.zerostudio.idea.editor.api.language.DocumentSymbolResolver
import com.zerostudio.idea.editor.api.language.SymbolResolutionRequest
import com.zerostudio.idea.editor.api.language.SymbolResolutionResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.ArrayDeque
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Deterministic, version-safe provider router for document outline requests.
 *
 * Providers are immutable after construction and are selected by language, descending priority,
 * then registration order. A provider failure is propagated; silently falling back after a parser
 * failure could publish an incomplete outline as if it were authoritative.
 *
 * close() prevents new requests immediately. Providers with an in-flight request are released
 * after the final request exits, so native parser resources are not closed underneath a parse.
 */
class DocumentSymbolResolverImpl(
  providers: Collection<DocumentSymbolProvider>,
) : DocumentSymbolResolver {
  private val lock = ReentrantLock()
  private val providers: List<DocumentSymbolProvider>
  private var activeRequests = 0
  private var closeRequested = false
  private var providersClosed = false

  init {
    val copy = providers.toList()
    require(copy.none { it.id.isBlank() }) { "Symbol provider IDs must not be blank" }
    require(copy.map { it.id }.distinct().size == copy.size) {
      "Symbol provider IDs must be unique"
    }
    this.providers = copy.withIndex()
      .sortedWith(compareByDescending<IndexedValue<DocumentSymbolProvider>> { it.value.priority }
        .thenBy { it.index })
      .map { it.value }
  }

  override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult? {
    val candidates = acquireCandidates(request)
    try {
      currentCoroutineContext().ensureActive()
      val provider = candidates.firstOrNull() ?: return null
      val result = provider.resolve(request)
      currentCoroutineContext().ensureActive()
      validateResult(provider, request, result)
      return result
    } finally {
      releaseRequest()
    }
  }

  override fun close() {
    val toClose = lock.withLock {
      if (closeRequested) return
      closeRequested = true
      takeProvidersForCloseIfIdle()
    }
    closeProviders(toClose)
  }

  private fun acquireCandidates(request: SymbolResolutionRequest): List<DocumentSymbolProvider> =
    lock.withLock {
      check(!closeRequested) { "Document symbol resolver is closed" }
      val compatible = providers.filter { it.supports(request.language) }
      activeRequests++
      compatible
    }

  private fun releaseRequest() {
    val toClose = lock.withLock {
      check(activeRequests > 0) { "Unbalanced symbol resolver request lease" }
      activeRequests--
      takeProvidersForCloseIfIdle()
    }
    closeProviders(toClose)
  }

  private fun takeProvidersForCloseIfIdle(): List<DocumentSymbolProvider> {
    if (!closeRequested || activeRequests != 0 || providersClosed) return emptyList()
    providersClosed = true
    return providers
  }

  private fun closeProviders(values: List<DocumentSymbolProvider>) {
    var failure: Throwable? = null
    values.forEach { provider ->
      try {
        provider.close()
      } catch (error: Throwable) {
        if (failure == null) failure = error else failure!!.addSuppressed(error)
      }
    }
    failure?.let { throw IllegalStateException("Failed to close symbol providers", it) }
  }

  private fun validateResult(
    provider: DocumentSymbolProvider,
    request: SymbolResolutionRequest,
    result: SymbolResolutionResult,
  ) {
    check(result.providerId == provider.id) {
      "Symbol provider '${provider.id}' returned result tagged '${result.providerId}'"
    }
    check(result.documentId == request.snapshot.documentId) {
      "Symbol provider returned a result for another document"
    }
    check(result.documentVersion == request.snapshot.version) {
      "Symbol provider returned a stale document version"
    }

    var visited = 0
    val pending = ArrayDeque<DocumentSymbol>()
    result.symbols.forEach(pending::addLast)
    while (pending.isNotEmpty()) {
      val symbol = pending.removeLast()
      visited++
      check(visited <= request.maxSymbols) {
        "Symbol provider exceeded the request symbol budget (${request.maxSymbols})"
      }
      check(symbol.range.end.byteOffset <= request.snapshot.byteLength) {
        "Symbol '${symbol.name}' range exceeds the snapshot document length"
      }
      check(symbol.selectionRange.end.byteOffset <= request.snapshot.byteLength) {
        "Symbol '${symbol.name}' selection range exceeds the snapshot document length"
      }
      symbol.children.forEach(pending::addLast)
    }
  }
}
