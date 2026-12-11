package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Copy-on-write registry. Mutations are serialized; readers only observe immutable snapshots.
 * Registration handles are generation-aware, so a stale handle cannot remove a replacement.
 */
class DefaultActionRegistry : ActionRegistry {
  private data class Entry(
    val definition: ActionDefinition,
    val handler: ActionHandler,
    val token: Long,
  )

  private val lock = Any()
  private val sequence = AtomicLong()
  private val entries = LinkedHashMap<ActionId, Entry>()
  private val mutableSnapshots = MutableStateFlow(RegistrySnapshot.empty())
  private var closed = false

  override val snapshots: StateFlow<RegistrySnapshot> = mutableSnapshots.asStateFlow()

  override fun register(handler: ActionHandler, mode: RegistrationMode): ActionRegistration {
    val definition = handler.definition
    val token = sequence.incrementAndGet()
    synchronized(lock) {
      check(!closed) { "ActionRegistry is closed" }
      val existing = entries[definition.id]
      check(existing == null || mode == RegistrationMode.REPLACE_EXISTING) {
        "Action '" + definition.id + "' is already registered"
      }
      entries[definition.id] = Entry(definition, handler, token)
      publishSnapshot()
    }
    return RegistrationHandle(definition.id, definition.providerId, token) {
      unregisterIfOwned(definition.id, token)
    }
  }

  override fun unregister(actionId: ActionId): Boolean = synchronized(lock) {
    check(!closed) { "ActionRegistry is closed" }
    if (entries.remove(actionId) == null) return@synchronized false
    publishSnapshot()
    true
  }

  override fun unregisterProvider(providerId: ActionProviderId): Int = synchronized(lock) {
    check(!closed) { "ActionRegistry is closed" }
    val ids = entries.entries.filter { it.value.definition.providerId == providerId }.map { it.key }
    if (ids.isEmpty()) return@synchronized 0
    ids.forEach(entries::remove)
    publishSnapshot()
    ids.size
  }

  override fun find(actionId: ActionId): ActionHandler? = mutableSnapshots.value[actionId]?.handler

  override fun query(query: ActionQuery): List<ActionHandler> =
    mutableSnapshots.value.query(query).map(RegisteredAction::handler)

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      entries.clear()
      publishSnapshot()
    }
  }

  private fun unregisterIfOwned(actionId: ActionId, token: Long) {
    synchronized(lock) {
      if (closed || entries[actionId]?.token != token) return
      entries.remove(actionId)
      publishSnapshot()
    }
  }

  private fun publishSnapshot() {
    val next = LinkedHashMap<ActionId, RegisteredAction>(entries.size)
    entries.forEach { (id, entry) ->
      next[id] = RegisteredAction(entry.definition, entry.handler)
    }
    mutableSnapshots.value = RegistrySnapshot(mutableSnapshots.value.version + 1L, next)
  }

  private class RegistrationHandle(
    override val actionId: ActionId,
    override val providerId: ActionProviderId,
    private val token: Long,
    private val unregister: () -> Unit,
  ) : ActionRegistration {
    private val closed = AtomicBoolean(false)
    override val isClosed: Boolean get() = closed.get()
    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }
    override fun toString(): String =
      "ActionRegistration(actionId=" + actionId + ", providerId=" + providerId +
        ", token=" + token + ", closed=" + isClosed + ")"
  }
}
