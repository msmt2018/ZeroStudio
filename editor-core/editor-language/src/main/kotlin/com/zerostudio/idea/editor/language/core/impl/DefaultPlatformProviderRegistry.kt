package com.zerostudio.idea.editor.language.core.impl

import com.zerostudio.idea.editor.language.core.api.CapabilityDescriptor
import com.zerostudio.idea.editor.language.core.api.CapabilityId
import com.zerostudio.idea.editor.language.core.api.PlatformDisposable
import com.zerostudio.idea.editor.language.core.api.PlatformResourceScope
import com.zerostudio.idea.editor.language.core.api.ProviderAvailability
import com.zerostudio.idea.editor.language.core.api.ProviderDescriptor
import com.zerostudio.idea.editor.language.core.api.ProviderId
import com.zerostudio.idea.editor.language.core.api.ProviderScope
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Runtime object paired with immutable metadata during provider registration. */
interface RegisteredPlatformProvider : PlatformDisposable {
  val descriptor: ProviderDescriptor
}

/** Immutable request dimensions used by the provider selector. */
data class ProviderSelectionRequest(
  val languageId: String,
  val capability: CapabilityDescriptor,
  val scope: ProviderScope,
  availableContextKeys: Set<String> = emptySet(),
  excludedProviderIds: Set<ProviderId> = emptySet(),
) {
  val availableContextKeys: Set<String> = availableContextKeys.toSet()
  val excludedProviderIds: Set<ProviderId> = excludedProviderIds.toSet()

  init {
    require(languageId.isNotBlank())
  }
}

/** Provider plus a stable registry generation at which it was selected. */
data class SelectedPlatformProvider(
  val provider: RegisteredPlatformProvider,
  val registryGeneration: Long,
)

/** Read-only view of the provider registry. */
interface PlatformProviderRegistry : PlatformDisposable {
  val generation: Long

  fun register(provider: RegisteredPlatformProvider): Boolean

  fun unregister(id: ProviderId): Boolean

  fun find(id: ProviderId): RegisteredPlatformProvider?

  fun snapshot(): List<ProviderDescriptor>

  fun select(request: ProviderSelectionRequest): List<SelectedPlatformProvider>
}

/**
 * Thread-safe registry with deterministic selection and close-safe provider ownership.
 *
 * Registry mutations affect subsequent selections only. A selection is a point-in-time snapshot;
 * providers must still make their own request/session lifetime safe. Registry disposal closes all
 * currently registered providers exactly once.
 */
class DefaultPlatformProviderRegistry : PlatformProviderRegistry {
  private val lock = ReentrantLock()
  private val providers = LinkedHashMap<ProviderId, RegisteredPlatformProvider>()
  private var currentGeneration = 0L
  private var disposed = false

  override val generation: Long
    get() = lock.withLock { currentGeneration }

  override fun register(provider: RegisteredPlatformProvider): Boolean {
    val descriptor = provider.descriptor
    val accepted = lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      if (providers.containsKey(descriptor.id)) {
        false
      } else {
        providers[descriptor.id] = provider
        currentGeneration++
        true
      }
    }
    if (!accepted) {
      provider.dispose()
    }
    return accepted
  }

  override fun unregister(id: ProviderId): Boolean {
    val removed = lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      providers.remove(id)?.also { currentGeneration++ }
    } ?: return false
    removed.dispose()
    return true
  }

  override fun find(id: ProviderId): RegisteredPlatformProvider? =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      providers[id]
    }

  override fun snapshot(): List<ProviderDescriptor> =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      providers.values.map { it.descriptor }
        .sortedWith(compareByDescending<ProviderDescriptor> { it.priority }.thenBy { it.id.value })
    }

  override fun select(request: ProviderSelectionRequest): List<SelectedPlatformProvider> =
    lock.withLock {
      check(!disposed) { "Platform provider registry is disposed" }
      val selected = providers.values
        .asSequence()
        .filter { it.descriptor.id !in request.excludedProviderIds }
        .filter { it.descriptor.availability == ProviderAvailability.ENABLED }
        .filter { it.descriptor.supportsLanguage(request.languageId) }
        .filter { it.descriptor.supports(request.capability.id) }
        .filter { it.descriptor.scope.ordinal <= request.scope.ordinal }
        .filter { request.availableContextKeys.containsAll(it.descriptor.requiredContextKeys) }
        .sortedWith(
          compareByDescending<RegisteredPlatformProvider> { it.descriptor.priority }
            .thenBy { it.descriptor.id.value },
        )
        .toList()

      val policySelected = when (request.capability.compositionPolicy) {
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.AUTHORITATIVE_SINGLE ->
          selected.take(1)
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.FALLBACK_CHAIN,
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.MERGE,
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.AGGREGATE,
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.STREAMING_AGGREGATE,
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.PARTITIONED_PARALLEL,
        com.zerostudio.idea.editor.language.core.api.ProviderCompositionPolicy.NESTED_ROUTING -> selected
      }

      policySelected.map { SelectedPlatformProvider(it, currentGeneration) }
    }

  override fun dispose() {
    val toDispose = lock.withLock {
      if (disposed) return
      disposed = true
      currentGeneration++
      val values = providers.values.toList()
      providers.clear()
      values
    }

    var failure: Throwable? = null
    toDispose.forEach { provider ->
      try {
        provider.dispose()
      } catch (error: Throwable) {
        if (failure == null) {
          failure = error
        } else {
          failure!!.addSuppressed(error)
        }
      }
    }
    failure?.let { throw IllegalStateException("Failed to dispose platform providers", it) }
  }
}

/** Reverse-order, idempotent resource owner. */
class DefaultPlatformResourceScope : PlatformResourceScope {
  private val lock = ReentrantLock()
  private val resources = ArrayList<PlatformDisposable>()
  private var disposed = false

  override val isDisposed: Boolean
    get() = lock.withLock { disposed }

  override fun register(resource: PlatformDisposable): Boolean {
    val accepted = lock.withLock {
      if (disposed) false else {
        resources += resource
        true
      }
    }
    if (!accepted) resource.dispose()
    return accepted
  }

  override fun detach(resource: PlatformDisposable): Boolean =
    lock.withLock {
      if (disposed) false else resources.remove(resource)
    }

  override fun dispose() {
    val toDispose = lock.withLock {
      if (disposed) return
      disposed = true
      resources.asReversed().toList().also { resources.clear() }
    }

    var failure: Throwable? = null
    toDispose.forEach { resource ->
      try {
        resource.dispose()
      } catch (error: Throwable) {
        if (failure == null) {
          failure = error
        } else {
          failure.addSuppressed(error)
        }
      }
    }
    failure?.let { throw IllegalStateException("Failed to dispose platform resources", it) }
  }
}
