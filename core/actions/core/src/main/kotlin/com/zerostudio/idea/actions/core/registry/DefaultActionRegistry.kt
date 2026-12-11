package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Copy-on-write registry. Mutations are serialized; readers only observe immutable snapshots.
 * Registration handles are generation-aware, so a stale handle cannot remove a replacement.
 */
class DefaultActionRegistry : ActionRegistry {
  private data class Entry(
    val definition: com.zerostudio.idea.actions.core.model.ActionDefinition,
    val handler: ActionHandler,
    val token: Long,
  )

  private val lock = Any()
  private var sequence = 0L
  private val entries = LinkedHashMap<ActionId, Entry>()
  private val mutableSnapshots = MutableStateFlow(RegistrySnapshot.empty())
  private var closed = false

  override val snapshots: StateFlow<RegistrySnapshot> = mutableSnapshots.asStateFlow()

  override fun register(
    handler: ActionHandler,
    mode: RegistrationMode,
  ): ActionRegistration = registerAll(listOf(handler), mode).single()

  override fun registerAll(
    handlers: Collection<ActionHandler>,
    mode: RegistrationMode,
  ): List<ActionRegistration> {
    val batch = handlers.toList()
    if (batch.isEmpty()) return emptyList()
    val ids = batch.map { it.definition.id }
    require(ids.distinct().size == ids.size) {
      "A registration batch cannot contain duplicate ActionId values"
    }

    return synchronized(lock) {
      check(!closed) { "ActionRegistry is closed" }
      batch.forEach { handler ->
        val existing = entries[handler.definition.id]
        check(existing == null || mode == RegistrationMode.REPLACE_EXISTING) {
          "Action '" + handler.definition.id + "' is already registered"
        }
      }

      // Stage all generation numbers before mutating the registry. Overflow or validation
      // failure therefore cannot leave a partially registered provider.
      var nextSequence = sequence
      val staged = batch.map { handler ->
        nextSequence = Math.incrementExact(nextSequence)
        Entry(handler.definition, handler, nextSequence)
      }
      sequence = nextSequence
      staged.forEach { entry -> entries[entry.definition.id] = entry }
      publishSnapshot()

      staged.map { entry ->
        RegistrationHandle(
          entry.definition.id,
          entry.definition.providerId,
          entry.token,
          isOwned = { synchronized(lock) { entries[entry.definition.id]?.token == entry.token } },
          unregister = { unregisterIfOwned(entry.definition.id, entry.token) },
        )
      }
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
    val ids = entries.entries
      .filter { it.value.definition.providerId == providerId }
      .map { it.key }
    if (ids.isEmpty()) return@synchronized 0
    ids.forEach(entries::remove)
    publishSnapshot()
    ids.size
  }

  override fun find(actionId: ActionId): ActionHandler? =
    mutableSnapshots.value[actionId]?.handler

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
    mutableSnapshots.value = RegistrySnapshot(
      Math.incrementExact(mutableSnapshots.value.version),
      next,
    )
  }

  private class RegistrationHandle(
    override val actionId: ActionId,
    override val providerId: ActionProviderId,
    private val token: Long,
    private val isOwned: () -> Boolean,
    private val unregister: () -> Unit,
  ) : ActionRegistration {
    private val closed = AtomicBoolean(false)
    override val isClosed: Boolean get() = closed.get() || !isOwned()

    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }

    override fun toString(): String =
      "ActionRegistration(actionId=" + actionId + ", providerId=" + providerId +
        ", token=" + token + ", closed=" + isClosed + ")"
  }
}
