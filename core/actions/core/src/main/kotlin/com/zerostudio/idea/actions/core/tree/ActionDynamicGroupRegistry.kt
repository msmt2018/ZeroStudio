package com.zerostudio.idea.actions.core.tree

import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

class ActionDynamicGroupRegistrySnapshot internal constructor(
  val version: Long,
  providers: Map<ActionProviderId, ActionDynamicGroupProvider>,
) {
  val providers: Map<ActionProviderId, ActionDynamicGroupProvider> =
    Collections.unmodifiableMap(LinkedHashMap(providers))

  operator fun get(providerId: ActionProviderId): ActionDynamicGroupProvider? = providers[providerId]

  companion object {
    val Empty = ActionDynamicGroupRegistrySnapshot(0L, emptyMap())
  }
}

/** Thread-safe dynamic-group provider registry with immutable versioned snapshots. */
class ActionDynamicGroupRegistry : AutoCloseable {
  private data class Entry(
    val provider: ActionDynamicGroupProvider,
    val token: Long,
  )

  private val lock = Any()
  private val entries = LinkedHashMap<ActionProviderId, Entry>()
  private var sequence = 0L
  private var closed = false
  @Volatile private var currentSnapshot = ActionDynamicGroupRegistrySnapshot(0L, emptyMap())

  fun snapshot(): ActionDynamicGroupRegistrySnapshot = currentSnapshot

  fun register(provider: ActionDynamicGroupProvider): AutoCloseable {
    val token = synchronized(lock) {
      check(!closed) { "ActionDynamicGroupRegistry is closed" }
      check(provider.providerId !in entries) {
        "Dynamic group provider '${provider.providerId}' is already registered"
      }
      sequence = Math.incrementExact(sequence)
      entries[provider.providerId] = Entry(provider, sequence)
      publish()
      sequence
    }
    return Registration(provider.providerId, token) {
      synchronized(lock) {
        if (entries[provider.providerId]?.token == token) {
          entries.remove(provider.providerId)
          publish()
        }
      }
    }
  }

  fun unregister(providerId: ActionProviderId): Boolean = synchronized(lock) {
    check(!closed) { "ActionDynamicGroupRegistry is closed" }
    if (entries.remove(providerId) == null) return@synchronized false
    publish()
    true
  }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      entries.clear()
      publish()
    }
  }

  private fun publish() {
    currentSnapshot = ActionDynamicGroupRegistrySnapshot(
      Math.incrementExact(currentSnapshot.version),
      entries.mapValues { it.value.provider },
    )
  }

  private class Registration(
    private val providerId: ActionProviderId,
    private val token: Long,
    private val unregister: () -> Unit,
  ) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }
    override fun toString(): String =
      "DynamicGroupRegistration(providerId=" + providerId + ", token=" + token + ")"
  }
}
