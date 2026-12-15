package com.zerostudio.idea.editor.presentation.folding

import com.zerostudio.idea.editor.api.features.FoldingProvider
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Immutable registration descriptor captured for one provider-registry generation.
 *
 * The provider is invoked by the presentation host; the registry does not launch coroutines,
 * retain document snapshots or decide when a provider should compute.
 */
data class FoldingProviderDescriptor internal constructor(
  val id: String,
  val priority: Int,
  val provider: FoldingProvider,
  internal val registrationToken: Long,
)

/** Stable immutable view of all providers at one registry generation. */
class FoldingProviderRegistrySnapshot internal constructor(
  val generation: Long,
  providers: List<FoldingProviderDescriptor>,
) {
  val providers: List<FoldingProviderDescriptor> =
    Collections.unmodifiableList(ArrayList(providers))
}

/**
 * Thread-safe owner of folding-provider registrations for one editor presentation instance.
 *
 * Registration IDs are unique. Higher priority providers are ordered first; ties are ordered by
 * stable provider ID. Closing a registration handle only removes the exact registration it
 * created, so closing an old handle cannot unregister a later replacement with the same ID.
 */
class FoldingProviderRegistry(
  private val maxProviders: Int = MAX_PROVIDERS,
) {
  init {
    require(maxProviders in 1..MAX_PROVIDERS) {
      "maxProviders must be between 1 and $MAX_PROVIDERS"
    }
  }

  private val lock = Any()
  private val registrations = LinkedHashMap<String, FoldingProviderDescriptor>()
  private var generation = 0L
  private var nextToken = 0L

  fun register(
    id: String,
    provider: FoldingProvider,
    priority: Int = 0,
  ): Registration {
    require(id.isNotBlank()) { "Folding provider ID must not be blank" }
    synchronized(lock) {
      require(!registrations.containsKey(id)) { "Folding provider '$id' is already registered" }
      require(registrations.size < maxProviders) {
        "Folding provider count exceeds the configured budget: $maxProviders"
      }
      check(nextToken < Long.MAX_VALUE) { "Folding provider registration token exhausted" }
      ensureCanAdvanceGeneration()
      val token = ++nextToken
      val descriptor = FoldingProviderDescriptor(id, priority, provider, token)
      registrations[id] = descriptor
      advanceGeneration()
      return Registration(this, id, token)
    }
  }

  fun snapshot(): FoldingProviderRegistrySnapshot = synchronized(lock) {
    val ordered = registrations.values.sortedWith(
      compareByDescending<FoldingProviderDescriptor> { it.priority }
        .thenBy { it.id },
    )
    FoldingProviderRegistrySnapshot(generation, ordered)
  }

  fun unregister(id: String): Boolean = synchronized(lock) {
    if (!registrations.containsKey(id)) return@synchronized false
    ensureCanAdvanceGeneration()
    registrations.remove(id)
    advanceGeneration()
    true
  }

  private fun unregister(id: String, token: Long): Boolean = synchronized(lock) {
    val current = registrations[id] ?: return@synchronized false
    if (current.registrationToken != token) return@synchronized false
    ensureCanAdvanceGeneration()
    registrations.remove(id)
    advanceGeneration()
    true
  }

  private fun ensureCanAdvanceGeneration() {
    check(generation < Long.MAX_VALUE) { "Folding provider registry generation exhausted" }
  }

  private fun advanceGeneration() {
    generation++
  }

  companion object {
    const val MAX_PROVIDERS = 256
  }

  class Registration internal constructor(
    private val owner: FoldingProviderRegistry,
    private val id: String,
    private val token: Long,
  ) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    val isClosed: Boolean get() = closed.get()

    override fun close() {
      if (closed.compareAndSet(false, true)) {
        owner.unregister(id, token)
      }
    }
  }
}
