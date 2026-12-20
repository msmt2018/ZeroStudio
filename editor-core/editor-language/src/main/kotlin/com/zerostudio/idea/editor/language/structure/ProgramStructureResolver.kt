package com.zerostudio.idea.editor.language.structure

import com.zerostudio.idea.editor.api.language.LanguageDescriptor
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Selects one compatible frontend and owns provider lifetime for every opened structure snapshot.
 *
 * Provider priority is descending; registration order breaks ties. A provider failure is
 * propagated rather than silently falling back, because fallback could disguise a broken or
 * incomplete authoritative frontend.
 */
interface ProgramStructureResolver : AutoCloseable {
  suspend fun open(request: ProgramStructureRequest): ProgramStructureSnapshot

  override fun close()
}

/**
 * Deterministic provider registry with snapshot-scoped provider leases.
 *
 * A provider is not closed while any snapshot it created remains open. Closing this resolver
 * rejects new requests immediately and defers provider shutdown until all active snapshots close.
 */
class ProgramStructureResolverImpl(
  providers: Collection<ProgramStructureProvider>,
) : ProgramStructureResolver {
  private val lock = ReentrantLock()
  private val providers: List<ProgramStructureProvider>
  private var activeLeases = 0
  private var closeRequested = false
  private var providersClosed = false

  init {
    val copy = providers.toList()
    require(copy.none { it.id.isBlank() }) { "Program structure provider IDs must not be blank" }
    require(copy.none { it.revision.isBlank() }) { "Program structure provider revisions must not be blank" }
    require(copy.map { it.id }.distinct().size == copy.size) {
      "Program structure provider IDs must be unique"
    }
    this.providers = copy.withIndex()
      .sortedWith(
        compareByDescending<IndexedValue<ProgramStructureProvider>> { it.value.priority }
          .thenBy { it.index },
      )
      .map { it.value }
  }

  override suspend fun open(request: ProgramStructureRequest): ProgramStructureSnapshot {
    val provider = acquireProvider(request.language)
    var snapshot: ProgramStructureSnapshot? = null
    var leaseTransferred = false
    var primaryFailure: Throwable? = null
    try {
      currentCoroutineContext().ensureActive()
      val opened = provider.open(request)
      snapshot = opened
      currentCoroutineContext().ensureActive()
      validateProviderResult(provider, request, opened)
      val leased = ProviderLeasedProgramStructureSnapshot(opened) {
        releaseLease()
      }
      leaseTransferred = true
      return leased
    } catch (error: Throwable) {
      primaryFailure = error
      throw error
    } finally {
      if (!leaseTransferred) {
        var cleanupFailure: Throwable? = null
        fun recordCleanupFailure(error: Throwable) {
          val primary = primaryFailure
          if (primary != null) {
            if (primary !== error) primary.addSuppressed(error)
          } else {
            val previous = cleanupFailure
            if (previous == null) cleanupFailure = error
            else if (previous !== error) previous.addSuppressed(error)
          }
        }
        try {
          snapshot?.close()
        } catch (error: Throwable) {
          recordCleanupFailure(error)
        }
        try {
          releaseLease()
        } catch (error: Throwable) {
          recordCleanupFailure(error)
        }
        if (primaryFailure == null) {
          cleanupFailure?.let { throw it }
        }
      }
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

  private fun acquireProvider(language: LanguageDescriptor): ProgramStructureProvider =
    lock.withLock {
      check(!closeRequested) { "Program structure resolver is closed" }
      val provider = providers.firstOrNull { it.supports(language) }
        ?: throw NoProgramStructureProviderException(language.id.value)
      activeLeases++
      provider
    }

  private fun releaseLease() {
    val toClose = lock.withLock {
      check(activeLeases > 0) { "Unbalanced program structure provider lease" }
      activeLeases--
      takeProvidersForCloseIfIdle()
    }
    closeProviders(toClose)
  }

  private fun takeProvidersForCloseIfIdle(): List<ProgramStructureProvider> {
    if (!closeRequested || activeLeases != 0 || providersClosed) return emptyList()
    providersClosed = true
    return providers
  }

  private fun validateProviderResult(
    provider: ProgramStructureProvider,
    request: ProgramStructureRequest,
    snapshot: ProgramStructureSnapshot,
  ) {
    check(snapshot.frontendId == provider.id) {
      "Provider '${provider.id}' returned snapshot tagged '${snapshot.frontendId}'"
    }
    check(snapshot.frontendRevision == provider.revision) {
      "Provider '${provider.id}' returned an unexpected frontend revision"
    }
    snapshot.validateAgainst(request)
  }

  private fun closeProviders(values: List<ProgramStructureProvider>) {
    var failure: Throwable? = null
    values.forEach { provider ->
      try {
        provider.close()
      } catch (error: Throwable) {
        if (failure == null) {
          failure = error
        } else {
          if (failure !== error) failure.addSuppressed(error)
        }
      }
    }
    failure?.let { throw IllegalStateException("Failed to close program structure providers", it) }
  }
}

/** No registered frontend can provide structure for the requested language. */
class NoProgramStructureProviderException(
  val languageId: String,
) : IllegalStateException("No program structure provider supports language '$languageId'")

/** Snapshot wrapper retaining the provider until the caller releases the snapshot. */
private class ProviderLeasedProgramStructureSnapshot(
  private val delegate: ProgramStructureSnapshot,
  private val release: () -> Unit,
) : ProgramStructureSnapshot {
  private val closeLock = Any()
  private var closed = false

  override val documentId get() = delegate.documentId
  override val documentVersion get() = delegate.documentVersion
  override val language get() = delegate.language
  override val frontendId get() = delegate.frontendId
  override val frontendRevision get() = delegate.frontendRevision
  override val rootId get() = delegate.rootId
  override val completeness get() = delegate.completeness

  override fun element(id: ProgramElementId): ProgramElement? {
    ensureOpen()
    return delegate.element(id)
  }

  override fun children(
    parentId: ProgramElementId,
    offset: Long,
    limit: Int,
  ): ProgramElementPage {
    ensureOpen()
    require(limit > 0) { "Child page limit must be greater than zero" }
    return delegate.children(parentId, offset, limit)
  }

  override fun close() {
    val shouldClose = synchronized(closeLock) {
      if (closed) {
        false
      } else {
        closed = true
        true
      }
    }
    if (!shouldClose) return

    var failure: Throwable? = null
    try {
      delegate.close()
    } catch (error: Throwable) {
      failure = error
    } finally {
      try {
        release()
      } catch (releaseError: Throwable) {
        if (failure == null) {
          failure = releaseError
        } else {
          if (failure !== releaseError) failure.addSuppressed(releaseError)
        }
      }
    }
    failure?.let { throw it }
  }

  private fun ensureOpen() {
    check(!synchronized(closeLock) { closed }) { "Program structure snapshot is closed" }
  }
}
