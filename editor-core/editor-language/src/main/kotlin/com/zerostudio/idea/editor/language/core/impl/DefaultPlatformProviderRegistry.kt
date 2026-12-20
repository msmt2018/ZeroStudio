package com.zerostudio.idea.editor.language.core.impl

import com.zerostudio.idea.editor.language.core.api.CapabilityDescriptor
import com.zerostudio.idea.editor.language.core.api.PlatformDisposable
import com.zerostudio.idea.editor.language.core.api.PlatformResourceScope
import com.zerostudio.idea.editor.language.core.api.ProviderAvailability
import com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy
import com.zerostudio.idea.editor.language.core.api.ProviderDescriptor
import com.zerostudio.idea.editor.language.core.api.ProviderId
import com.zerostudio.idea.editor.language.core.api.ProviderScope
import java.util.Collections
import java.lang.ref.ReferenceQueue
import java.lang.ref.WeakReference
import java.util.HashSet
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Runtime object paired with immutable metadata during provider registration. */
interface RegisteredPlatformProvider : PlatformDisposable {
  val descriptor: ProviderDescriptor
}

/** Immutable request dimensions used by the provider selector. */
class ProviderSelectionRequest(
  val languageId: String,
  val capability: CapabilityDescriptor,
  val scope: ProviderScope,
  availableContextKeys: Set<String> = emptySet(),
  excludedProviderIds: Set<ProviderId> = emptySet(),
) {
  val availableContextKeys: Set<String> =
    Collections.unmodifiableSet(LinkedHashSet(availableContextKeys))
  val excludedProviderIds: Set<ProviderId> =
    Collections.unmodifiableSet(LinkedHashSet(excludedProviderIds))

  init {
    require(languageId.isNotBlank())
  }
}

/** Provider plus a stable registry generation at which it was selected. */
data class SelectedPlatformProvider(
  val provider: RegisteredPlatformProvider,
  val registryGeneration: Long,
)

/**
 * A reference-counted provider handle. The provider remains alive until this lease is closed,
 * even if it is concurrently unregistered or the registry is disposed.
 */
class PlatformProviderLease internal constructor(
  val provider: RegisteredPlatformProvider,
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

/** Read-only view of the provider registry. */
interface PlatformProviderRegistry : PlatformDisposable {
  val generation: Long

  fun register(provider: RegisteredPlatformProvider): Boolean

  fun unregister(id: ProviderId): Boolean

  /** Point-in-time lookup. Use [acquire] when the provider will be invoked. */
  fun find(id: ProviderId): RegisteredPlatformProvider?

  fun snapshot(): List<ProviderDescriptor>

  /** Point-in-time selection. Use [acquire] for lifetime-safe invocation. */
  fun select(request: ProviderSelectionRequest): List<SelectedPlatformProvider>

  /** Acquires lifetime-safe handles for all providers matching the request. */
  fun acquire(request: ProviderSelectionRequest): List<PlatformProviderLease>
}

/**
 * Weak identity set used to remember retired provider instances without retaining their object
 * graphs for the lifetime of a long-running workspace registry.
 *
 * Equality is referential rather than provider-defined equality: two provider instances with
 * equal descriptors or custom equals implementations still have independent lifecycles.
 */
private class WeakIdentitySet<T : Any> {
  private class IdentityReference<T : Any>(
    value: T,
    queue: ReferenceQueue<T>? = null,
  ) : WeakReference<T>(value, queue) {
    private val identityHash = System.identityHashCode(value)

    override fun hashCode(): Int = identityHash

    override fun equals(other: Any?): Boolean {
      if (this === other) return true
      if (other !is IdentityReference<*>) return false
      val value = get() ?: return false
      return value === other.get()
    }
  }

  private val queue = ReferenceQueue<T>()
  private val entries = HashSet<IdentityReference<T>>()

  fun add(value: T) {
    expungeCollected()
    entries.add(IdentityReference(value, queue))
  }

  fun contains(value: T): Boolean {
    expungeCollected()
    return entries.contains(IdentityReference(value))
  }

  @Suppress("UNCHECKED_CAST")
  private fun expungeCollected() {
    while (true) {
      val reference = queue.poll() as IdentityReference<T>? ?: return
      entries.remove(reference)
    }
  }
}

/**
 * Thread-safe registry with deterministic selection and deferred disposal.
 *
 * Removing a provider prevents new acquisitions immediately. Existing leases remain valid and
 * the provider is disposed exactly once after the final lease is released.
 */
class DefaultPlatformProviderRegistry : PlatformProviderRegistry {
  private class Entry(val provider: RegisteredPlatformProvider) {
    var leases: Int = 0
    var retired: Boolean = false
    var disposalClaimed: Boolean = false
  }

  private val lock = ReentrantLock()
  private val providers = LinkedHashMap<ProviderId, Entry>()
  private val retiredProviders = WeakIdentitySet<RegisteredPlatformProvider>()
  private var currentGeneration = 0L
  private var disposed = false

  override val generation: Long
    get() = lock.withLock { currentGeneration }

  override fun register(provider: RegisteredPlatformProvider): Boolean {
    val id = provider.descriptor.id
    val registration = lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      val existing = providers[id]
      if (retiredProviders.contains(provider)) {
        false to true
      } else if (existing != null) {
        false to (existing.provider === provider)
      } else {
        providers[id] = Entry(provider)
        currentGeneration++
        true to false
      }
    }
    if (!registration.first && !registration.second) provider.dispose()
    return registration.first
  }

  override fun unregister(id: ProviderId): Boolean {
    val retiredEntry = lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      val entry = providers.remove(id) ?: return false
      entry.retired = true
      retiredProviders.add(entry.provider)
      currentGeneration++
      claimDisposalIfUnused(entry)
    }
    retiredEntry?.dispose()
    return true
  }

  override fun find(id: ProviderId): RegisteredPlatformProvider? =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      providers[id]?.provider
    }

  override fun snapshot(): List<ProviderDescriptor> =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      providers.values.map { it.provider.descriptor }
        .sortedWith(compareByDescending<ProviderDescriptor> { it.priority }.thenBy { it.id.value })
    }

  override fun select(request: ProviderSelectionRequest): List<SelectedPlatformProvider> =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      selectEntries(request).map { SelectedPlatformProvider(it.provider, currentGeneration) }
    }

  override fun acquire(request: ProviderSelectionRequest): List<PlatformProviderLease> =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      val selectedGeneration = currentGeneration
      selectEntries(request).map { entry ->
        entry.leases++
        PlatformProviderLease(entry.provider, selectedGeneration) { release(entry) }
      }
    }

  private fun selectEntries(request: ProviderSelectionRequest): List<Entry> {
    val selected = providers.values
      .asSequence()
      .filter { it.provider.descriptor.id !in request.excludedProviderIds }
      .filter { it.provider.descriptor.availability == ProviderAvailability.ENABLED }
      .filter { it.provider.descriptor.supportsLanguage(request.languageId) }
      .filter { entry ->
        entry.provider.descriptor.supports(request.capability.id) &&
          entry.provider.descriptor.capabilities.containsAll(request.capability.requiredCapabilities)
      }
      // A longer-lived provider may serve a narrower request; the reverse is unsafe.
      .filter { it.provider.descriptor.scope.ordinal >= request.scope.ordinal }
      .filter { request.availableContextKeys.containsAll(it.provider.descriptor.requiredContextKeys) }
      .sortedWith(
        compareByDescending<Entry> { it.provider.descriptor.priority }
          .thenBy { it.provider.descriptor.id.value },
      )
      .toList()

    return when (request.capability.compositionPolicy) {
      ProviderCompositionPolicy.AUTHORITATIVE_SINGLE -> selected.take(1)
      ProviderCompositionPolicy.FALLBACK_CHAIN,
      ProviderCompositionPolicy.MERGE,
      ProviderCompositionPolicy.AGGREGATE,
      ProviderCompositionPolicy.STREAMING_AGGREGATE,
      ProviderCompositionPolicy.PARTITIONED_PARALLEL,
      ProviderCompositionPolicy.NESTED_ROUTING -> selected
    }
  }

  private fun release(entry: Entry) {
    val toDispose = lock.withLock {
      check(entry.leases > 0) { "Provider lease count underflow" }
      entry.leases--
      claimDisposalIfUnused(entry)
    }
    toDispose?.dispose()
  }

  /** Must be called while holding [lock]. */
  private fun claimDisposalIfUnused(entry: Entry): RegisteredPlatformProvider? {
    if (!entry.retired || entry.leases != 0 || entry.disposalClaimed) return null
    entry.disposalClaimed = true
    return entry.provider
  }

  override fun dispose() {
    val toDispose = lock.withLock {
      if (disposed) return
      disposed = true
      currentGeneration++
      val entries = providers.values.toList()
      providers.clear()
      entries.forEach {
        it.retired = true
        retiredProviders.add(it.provider)
      }
      entries.mapNotNull(::claimDisposalIfUnused)
    }
    disposeAll(toDispose, "Failed to dispose platform providers")
  }

  private fun disposeAll(resources: List<PlatformDisposable>, message: String) {
    var failure: Throwable? = null
    resources.forEach { resource ->
      try {
        resource.dispose()
      } catch (error: Throwable) {
        val previous = failure
        if (previous == null) failure = error else if (previous !== error) previous.addSuppressed(error)
      }
    }
    failure?.let { throw IllegalStateException(message, it) }
  }
}

/** Reverse-order resource owner with identity-based, exactly-once registration. */
class DefaultPlatformResourceScope : PlatformResourceScope {
  private val lock = ReentrantLock()
  private val resources = ArrayList<PlatformDisposable>()
  private val identities = IdentityHashMap<PlatformDisposable, Boolean>()
  private val disposedResources = WeakIdentitySet<PlatformDisposable>()
  private var disposed = false

  override val isDisposed: Boolean
    get() = lock.withLock { disposed }

  override fun register(resource: PlatformDisposable): Boolean {
    val registration = lock.withLock {
      when {
        disposed && disposedResources.contains(resource) -> false to true
        disposed -> {
          disposedResources.add(resource)
          false to false
        }
        identities.containsKey(resource) -> false to true
        else -> {
          resources += resource
          identities[resource] = true
          true to false
        }
      }
    }
    if (!registration.first && !registration.second) resource.dispose()
    return registration.first
  }

  override fun detach(resource: PlatformDisposable): Boolean =
    lock.withLock {
      if (disposed || !identities.containsKey(resource)) false
      else {
        identities.remove(resource)
        val index = resources.indexOfFirst { it === resource }
        if (index >= 0) resources.removeAt(index)
        true
      }
    }

  override fun dispose() {
    val toDispose = lock.withLock {
      if (disposed) return
      disposed = true
      resources.asReversed().toList().also {
        it.forEach(disposedResources::add)
        resources.clear()
        identities.clear()
      }
    }
    var failure: Throwable? = null
    toDispose.forEach { resource ->
      try {
        resource.dispose()
      } catch (error: Throwable) {
        val previous = failure
        if (previous == null) failure = error else if (previous !== error) previous.addSuppressed(error)
      }
    }
    failure?.let { throw IllegalStateException("Failed to dispose platform resources", it) }
  }
}
