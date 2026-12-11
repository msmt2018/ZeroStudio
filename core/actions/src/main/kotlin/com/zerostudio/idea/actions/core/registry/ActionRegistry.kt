package com.zerostudio.idea.actions.core.registry

import com.zerostudio.idea.actions.core.definition.ActionDefinition
import com.zerostudio.idea.actions.core.definition.ActionHandler
import com.zerostudio.idea.actions.core.identity.ActionId
import com.zerostudio.idea.actions.core.identity.ActionProviderId
import java.io.Closeable
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

/** Immutable registered action pair. */
data class RegisteredAction(
    val definition: ActionDefinition,
    val handler: ActionHandler
)

/** Immutable point-in-time view; callers cannot mutate the registry through this object. */
class RegistrySnapshot internal constructor(
    val version: Long,
    actions: Map<ActionId, RegisteredAction>
) {
    val actions: Map<ActionId, RegisteredAction> =
        Collections.unmodifiableMap(LinkedHashMap(actions))

    operator fun get(id: ActionId): RegisteredAction? = actions[id]
    fun findByProvider(providerId: ActionProviderId): List<RegisteredAction> =
        actions.values.filter { it.definition.providerId == providerId }
}

/** Closing a handle only removes the exact registration represented by that handle. */
class ActionRegistration internal constructor(
    private val closeAction: () -> Unit
) : Closeable {
    private val closed = AtomicBoolean(false)
    val isClosed: Boolean get() = closed.get()

    override fun close() {
        if (closed.compareAndSet(false, true)) closeAction()
    }
}

class DuplicateActionException(id: ActionId) :
    IllegalStateException("Action '${id.value}' is already registered")

class MissingActionException(id: ActionId) :
    NoSuchElementException("Action '${id.value}' is not registered")

/** Thread-safe registry with atomic writes and immutable read snapshots. */
interface ActionRegistry {
    val version: Long
    fun register(definition: ActionDefinition, handler: ActionHandler): ActionRegistration
    fun replace(definition: ActionDefinition, handler: ActionHandler): ActionRegistration
    fun unregister(id: ActionId, providerId: ActionProviderId): Boolean
    fun unregisterProvider(providerId: ActionProviderId): Int
    fun find(id: ActionId): RegisteredAction?
    fun snapshot(): RegistrySnapshot
}

/**
 * Production in-memory implementation.
 *
 * All mutations are serialized under one short critical section. Snapshot construction copies the
 * index once; renderers and readers never receive mutable internal collections. Provider removal
 * is one atomic version transition. Registration tokens prevent an obsolete handle from removing
 * a newer explicit replacement.
 */
class DefaultActionRegistry : ActionRegistry {
    private val lock = Any()
    private val entries = LinkedHashMap<ActionId, RegisteredAction>()
    private val registrationTokens = HashMap<ActionId, Long>()
    private var currentVersion = 0L
    private var nextToken = 0L

    override val version: Long
        get() = synchronized(lock) { currentVersion }

    override fun register(
        definition: ActionDefinition,
        handler: ActionHandler
    ): ActionRegistration = synchronized(lock) {
        if (entries.containsKey(definition.id)) throw DuplicateActionException(definition.id)
        nextToken = Math.incrementExact(nextToken)
        val token = nextToken
        entries[definition.id] = RegisteredAction(definition, handler)
        registrationTokens[definition.id] = token
        currentVersion = Math.incrementExact(currentVersion)
        registration(definition.id, token)
    }

    override fun replace(
        definition: ActionDefinition,
        handler: ActionHandler
    ): ActionRegistration = synchronized(lock) {
        nextToken = Math.incrementExact(nextToken)
        val token = nextToken
        entries[definition.id] = RegisteredAction(definition, handler)
        registrationTokens[definition.id] = token
        currentVersion = Math.incrementExact(currentVersion)
        registration(definition.id, token)
    }

    override fun unregister(id: ActionId, providerId: ActionProviderId): Boolean =
        synchronized(lock) {
            val existing = entries[id] ?: return@synchronized false
            if (existing.definition.providerId != providerId) return@synchronized false
            entries.remove(id)
            registrationTokens.remove(id)
            currentVersion++
            true
        }

    override fun unregisterProvider(providerId: ActionProviderId): Int = synchronized(lock) {
        val ids = entries.values.asSequence()
            .filter { it.definition.providerId == providerId }
            .map { it.definition.id }
            .toList()
        if (ids.isEmpty()) return@synchronized 0
        ids.forEach {
            entries.remove(it)
            registrationTokens.remove(it)
        }
        currentVersion++
        ids.size
    }

    override fun find(id: ActionId): RegisteredAction? =
        synchronized(lock) { entries[id] }

    override fun snapshot(): RegistrySnapshot = synchronized(lock) {
        RegistrySnapshot(currentVersion, entries)
    }

    private fun registration(id: ActionId, token: Long) = ActionRegistration {
        synchronized(lock) {
            if (registrationTokens[id] == token) {
                entries.remove(id)
                registrationTokens.remove(id)
                currentVersion++
            }
        }
    }
}
