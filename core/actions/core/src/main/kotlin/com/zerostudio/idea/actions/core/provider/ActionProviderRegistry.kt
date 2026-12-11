package com.zerostudio.idea.actions.core.provider

import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.registry.ActionRegistry
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

interface ActionProviderRegistration : AutoCloseable {
  val providerId: ActionProviderId
  val isClosed: Boolean
  override fun close()
}

/**
 * Owns provider lifetimes and atomically installs/removes each provider's complete action set.
 * Provider IDs are unique within this registry; stale registration handles cannot unregister a
 * later provider generation using the same ID.
 */
class ActionProviderRegistry(
  private val actionRegistry: ActionRegistry,
  private val taskRegistry: ActionTaskRegistry,
) : AutoCloseable {
  private data class Entry(
    val token: Long,
    val registrations: List<com.zerostudio.idea.actions.core.registry.ActionRegistration>,
  )

  private val lock = Any()
  private val providers = LinkedHashMap<ActionProviderId, Entry>()
  private var sequence = 0L
  private var closed = false

  fun register(provider: ActionProvider): ActionProviderRegistration {
    val handlers = provider.actions().toList()
    require(handlers.isNotEmpty()) { "ActionProvider '${provider.id}' returned no actions" }
    require(handlers.all { it.definition.providerId == provider.id }) {
      "Every action registered by provider '${provider.id}' must use the same providerId"
    }

    return synchronized(lock) {
      check(!closed) { "ActionProviderRegistry is closed" }
      check(provider.id !in providers) {
        "ActionProvider '${provider.id}' is already registered"
      }
      val token = Math.incrementExact(sequence)
      val registrations = actionRegistry.registerAll(handlers)
      sequence = token
      providers[provider.id] = Entry(token, Collections.unmodifiableList(registrations))
      ProviderRegistration(
        provider.id,
        token,
        isOwned = { synchronized(lock) { providers[provider.id]?.token == token } },
        unregister = { unregisterIfOwned(provider.id, token) },
      )
    }
  }

  fun unregister(providerId: ActionProviderId): Boolean {
    val removed = synchronized(lock) {
      check(!closed) { "ActionProviderRegistry is closed" }
      providers.remove(providerId) != null
    }
    if (!removed) return false
    taskRegistry.cancelProvider(providerId, ActionCancellation.PROVIDER_UNREGISTERED)
    actionRegistry.unregisterProvider(providerId)
    return true
  }

  fun contains(providerId: ActionProviderId): Boolean = synchronized(lock) {
    providers.containsKey(providerId)
  }

  fun snapshot(): Set<ActionProviderId> = synchronized(lock) {
    Collections.unmodifiableSet(LinkedHashSet(providers.keys))
  }

  override fun close() {
    val providerIds = synchronized(lock) {
      if (closed) return
      closed = true
      providers.keys.toList().also { providers.clear() }
    }
    providerIds.forEach { providerId ->
      taskRegistry.cancelProvider(providerId, ActionCancellation.PROVIDER_UNREGISTERED)
      actionRegistry.unregisterProvider(providerId)
    }
  }

  private fun unregisterIfOwned(providerId: ActionProviderId, token: Long) {
    val removed = synchronized(lock) {
      if (closed || providers[providerId]?.token != token) {
        false
      } else {
        providers.remove(providerId)
        true
      }
    }
    if (!removed) return
    taskRegistry.cancelProvider(providerId, ActionCancellation.PROVIDER_UNREGISTERED)
    actionRegistry.unregisterProvider(providerId)
  }

  private class ProviderRegistration(
    override val providerId: ActionProviderId,
    private val token: Long,
    private val isOwned: () -> Boolean,
    private val unregister: () -> Unit,
  ) : ActionProviderRegistration {
    private val closed = AtomicBoolean(false)
    override val isClosed: Boolean get() = closed.get() || !isOwned()

    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }

    override fun toString(): String =
      "ActionProviderRegistration(providerId=" + providerId +
        ", token=" + token + ", closed=" + isClosed + ")"
  }
}
