package com.zerostudio.idea.editor.language.impl

import com.zerostudio.idea.editor.language.api.FrontendId
import com.zerostudio.idea.editor.language.api.LanguageFile
import com.zerostudio.idea.editor.language.api.LanguageFrontend
import com.zerostudio.idea.editor.language.api.LanguageFrontendCapabilities
import com.zerostudio.idea.editor.language.api.LanguageStructureSnapshot
import com.zerostudio.idea.editor.language.api.ParserRequest
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.HashSet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Immutable frontend registration policy. */
data class LanguageFrontendRegistration(
  val frontend: LanguageFrontend,
  val priority: Int = 0,
) {
  init {
    require(frontend.revision.isNotBlank())
    require(frontend.supportedLanguages.none { it.isBlank() })
  }
}

/** Capabilities required by a frontend selection request. */
data class LanguageFrontendSelectionRequest(
  val languageId: String,
  val syntaxStructure: Boolean = true,
  val lexicalTokens: Boolean = false,
  val incrementalUpdates: Boolean = false,
  val declarations: Boolean = false,
  val references: Boolean = false,
  val semanticResolution: Boolean = false,
  val documentation: Boolean = false,
  val excludedFrontendIds: Set<FrontendId> = emptySet(),
) {
  init {
    require(languageId.isNotBlank())
    require(!incrementalUpdates || syntaxStructure)
    require(!semanticResolution || declarations)
  }

  fun accepts(capabilities: LanguageFrontendCapabilities): Boolean =
    (!syntaxStructure || capabilities.syntaxStructure) &&
      (!lexicalTokens || capabilities.lexicalTokens) &&
      (!incrementalUpdates || capabilities.incrementalUpdates) &&
      (!declarations || capabilities.declarations) &&
      (!references || capabilities.references) &&
      (!semanticResolution || capabilities.semanticResolution) &&
      (!documentation || capabilities.documentation)
}

data class SelectedLanguageFrontend(
  val frontend: LanguageFrontend,
  val priority: Int,
  val registryGeneration: Long,
)

class LanguageFrontendLease internal constructor(
  val frontend: LanguageFrontend,
  val registryGeneration: Long,
  private val releaseAction: () -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  val isClosed: Boolean
    get() = closed.get()

  override fun close() {
    if (closed.compareAndSet(false, true)) releaseAction()
  }
}

interface LanguageFrontendRegistry : AutoCloseable {
  val generation: Long

  fun register(registration: LanguageFrontendRegistration): Boolean

  fun unregister(id: FrontendId): Boolean

  fun select(request: LanguageFrontendSelectionRequest): List<SelectedLanguageFrontend>

  fun acquire(request: LanguageFrontendSelectionRequest): List<LanguageFrontendLease>

  override fun close()
}

/**
 * Weak identity set for retired frontend instances. It prevents resurrection without keeping
 * closed frontend object graphs alive for the lifetime of a workspace registry.
 */
private class WeakFrontendIdentitySet {
  private class IdentityReference(
    value: LanguageFrontend,
    queue: ReferenceQueue<LanguageFrontend>? = null,
  ) : WeakReference<LanguageFrontend>(value, queue) {
    private val identityHash = System.identityHashCode(value)

    override fun hashCode(): Int = identityHash

    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (other !is IdentityReference) return false
      val value = get() ?: return false
      return value === other.get()
    }
  }

  private val queue = ReferenceQueue<LanguageFrontend>()
  private val entries = HashSet<IdentityReference>()

  fun add(frontend: LanguageFrontend) {
    expungeCollected()
    entries.add(IdentityReference(frontend, queue))
  }

  fun contains(frontend: LanguageFrontend): Boolean {
    expungeCollected()
    return entries.contains(IdentityReference(frontend))
  }

  private fun expungeCollected() {
    while (true) {
      val reference = queue.poll() as IdentityReference? ?: return
      entries.remove(reference)
    }
  }
}

/**
 * Thread-safe frontend registry with deterministic selection and deferred disposal.
 * Unregistering prevents new sessions immediately; active leases retain the frontend.
 */
class DefaultLanguageFrontendRegistry : LanguageFrontendRegistry {
  private class Entry(val registration: LanguageFrontendRegistration) {
    val supportedLanguages: Set<String> =
      Collections.unmodifiableSet(LinkedHashSet(registration.frontend.supportedLanguages))
    val capabilities: LanguageFrontendCapabilities = registration.frontend.capabilities
    var leases: Int = 0
    var retired: Boolean = false
    var disposalClaimed: Boolean = false
  }

  private val lock = ReentrantLock()
  private val entries = LinkedHashMap<FrontendId, Entry>()
  private val retiredFrontends = WeakFrontendIdentitySet()
  private var currentGeneration = 0L
  private var closed = false

  override val generation: Long
    get() = lock.withLock { currentGeneration }

  override fun register(registration: LanguageFrontendRegistration): Boolean {
    val frontend = registration.frontend
    val result = lock.withLock {
      check(!closed) { "Language frontend registry is closed" }
      val existing = entries[frontend.id]
      if (retiredFrontends.contains(frontend)) {
        false to true
      } else if (existing != null) {
        false to (existing.registration.frontend === frontend)
      } else {
        entries[frontend.id] = Entry(registration)
        currentGeneration++
        true to false
      }
    }
    if (!result.first && !result.second) frontend.close()
    return result.first
  }

  override fun unregister(id: FrontendId): Boolean {
    val dispose = lock.withLock {
      check(!closed) { "Language frontend registry is closed" }
      val entry = entries.remove(id) ?: return false
      entry.retired = true
      retiredFrontends.add(entry.registration.frontend)
      currentGeneration++
      claimDisposal(entry)
    }
    dispose?.close()
    return true
  }

  override fun select(
    request: LanguageFrontendSelectionRequest,
  ): List<SelectedLanguageFrontend> = lock.withLock {
    check(!closed) { "Language frontend registry is closed" }
    selectEntries(request).map {
      SelectedLanguageFrontend(it.registration.frontend, it.registration.priority, currentGeneration)
    }
  }

  override fun acquire(
    request: LanguageFrontendSelectionRequest,
  ): List<LanguageFrontendLease> = lock.withLock {
    check(!closed) { "Language frontend registry is closed" }
    val selectedGeneration = currentGeneration
    selectEntries(request).map { entry ->
      entry.leases++
      LanguageFrontendLease(entry.registration.frontend, selectedGeneration) { release(entry) }
    }
  }

  private fun selectEntries(request: LanguageFrontendSelectionRequest): List<Entry> =
    entries.values.asSequence()
      .filter { it.registration.frontend.id !in request.excludedFrontendIds }
      .filter {
        "*" in it.supportedLanguages || request.languageId in it.supportedLanguages
      }
      .filter { request.accepts(it.capabilities) }
      .sortedWith(
        compareByDescending<Entry> { it.registration.priority }
          .thenBy { it.registration.frontend.id.value },
      )
      .toList()

  private fun release(entry: Entry) {
    val dispose = lock.withLock {
      check(entry.leases > 0) { "Frontend lease count underflow" }
      entry.leases--
      claimDisposal(entry)
    }
    dispose?.close()
  }

  private fun claimDisposal(entry: Entry): LanguageFrontend? {
    if (!entry.retired || entry.leases != 0 || entry.disposalClaimed) return null
    entry.disposalClaimed = true
    return entry.registration.frontend
  }

  override fun close() {
    val toClose = lock.withLock {
      if (closed) return
      closed = true
      currentGeneration++
      val all = entries.values.toList()
      entries.clear()
      all.forEach {
        it.retired = true
        retiredFrontends.add(it.registration.frontend)
      }
      all.mapNotNull(::claimDisposal)
    }
    var failure: Throwable? = null
    toClose.forEach { frontend ->
      try {
        frontend.close()
      } catch (error: Throwable) {
        val previous = failure
        if (previous == null) failure = error else if (previous !== error) previous.addSuppressed(error)
      }
    }
    failure?.let { throw IllegalStateException("Failed to close language frontends", it) }
  }
}

/** Session retains its frontend until the neutral snapshot is closed. */
class LanguageFrontendSession internal constructor(
  val snapshot: LanguageStructureSnapshot,
  private val lease: LanguageFrontendLease,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  val frontendId: FrontendId
    get() = lease.frontend.id

  val isClosed: Boolean
    get() = closed.get()

  fun requireSnapshot(): LanguageStructureSnapshot {
    check(!closed.get()) { "Language frontend session is closed" }
    return snapshot
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    var failure: Throwable? = null
    try {
      snapshot.close()
    } catch (error: Throwable) {
      failure = error
    }
    try {
      lease.close()
    } catch (error: Throwable) {
      val previous = failure
      if (previous == null) failure = error else if (previous !== error) previous.addSuppressed(error)
    }
    failure?.let { throw IllegalStateException("Failed to close language frontend session", it) }
  }
}

/** Opens and validates parse sessions against exact document/frontend revisions. */
class LanguageFrontendSessionFactory(
  private val registry: LanguageFrontendRegistry,
) {
  suspend fun open(
    file: LanguageFile,
    request: ParserRequest = ParserRequest(file),
    selection: LanguageFrontendSelectionRequest = LanguageFrontendSelectionRequest(
      languageId = file.language.id.value,
    ),
  ): LanguageFrontendSession {
    require(request.file.snapshot.documentId == file.snapshot.documentId) {
      "Parser request belongs to a different document"
    }
    require(request.file.snapshot.version == file.snapshot.version) {
      "Parser request belongs to a different document version"
    }
    require(request.file.language.id == file.language.id) {
      "Parser request language does not match the input file"
    }
    require(selection.languageId == file.language.id.value) {
      "Frontend selection language does not match the input file"
    }
    val leases = registry.acquire(selection)
    val lease = leases.firstOrNull()
      ?: throw NoSuchElementException(
        "No language frontend supports '${selection.languageId}' with the requested capabilities",
      )
    var unusedLeaseFailure: Throwable? = null
    leases.drop(1).forEach { unused ->
      try {
        unused.close()
      } catch (error: Throwable) {
        val previous = unusedLeaseFailure
        if (previous == null) unusedLeaseFailure = error
        else if (previous !== error) previous.addSuppressed(error)
      }
    }
    unusedLeaseFailure?.let { error ->
      try {
        lease.close()
      } catch (closeError: Throwable) {
        if (error !== closeError) error.addSuppressed(closeError)
      }
      throw error
    }
    var snapshot: LanguageStructureSnapshot? = null
    try {
      request.cancellation.ensureActive()
      val parsed = lease.frontend.open(file, request)
      snapshot = parsed
      request.cancellation.ensureActive()
      val expected = com.zerostudio.idea.editor.language.api.LanguageFileIdentity(
        documentId = file.snapshot.documentId,
        documentVersion = file.snapshot.version,
        languageId = file.language.id.value,
        frontendId = lease.frontend.id,
        frontendRevision = lease.frontend.revision,
      )
      check(parsed.identity == expected) {
        "Frontend '${lease.frontend.id.value}' returned a snapshot for a different input revision"
      }
      return LanguageFrontendSession(parsed, lease)
    } catch (error: Throwable) {
      try {
        snapshot?.close()
      } catch (closeError: Throwable) {
        if (error !== closeError) error.addSuppressed(closeError)
      }
      try {
        lease.close()
      } catch (leaseError: Throwable) {
        if (error !== leaseError) error.addSuppressed(leaseError)
      }
      throw error
    }
  }
}
