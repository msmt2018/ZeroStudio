package com.zerostudio.idea.editor.analysis.symbol

import com.zerostudio.idea.editor.api.language.DocumentSymbolProvider
import com.zerostudio.idea.editor.api.language.DocumentSymbolResolver
import com.zerostudio.idea.editor.api.language.SymbolResolutionContractException
import com.zerostudio.idea.editor.api.language.SymbolResolutionRequest
import com.zerostudio.idea.editor.api.language.SymbolResolutionResult
import com.zerostudio.idea.editor.api.language.validateAgainst
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Deterministic, version-safe provider router for document outline requests.
 * Delegates all identity/version/range/hierarchy/budget validation to
 * [SymbolResolutionResult.validateAgainst] so there is one authoritative contract validator.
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
      .sortedWith(
        compareByDescending<IndexedValue<DocumentSymbolProvider>> { it.value.priority }
          .thenBy { it.index },
      )
      .map { it.value }
  }

  override suspend fun resolve(request: SymbolResolutionRequest): SymbolResolutionResult? {
    val candidates = acquireCandidates(request)
    try {
      currentCoroutineContext().ensureActive()
      val provider = candidates.firstOrNull() ?: return null
      val result = provider.resolve(request)
      currentCoroutineContext().ensureActive()
      if (result.providerId != provider.id) {
        throw SymbolResolutionContractException(
          "Symbol provider '${provider.id}' returned result tagged '${result.providerId}'",
        )
      }
      result.validateAgainst(request)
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
}