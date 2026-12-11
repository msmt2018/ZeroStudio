package com.zerostudio.idea.actions.core.state

import com.zerostudio.idea.actions.core.definition.ActionState
import com.zerostudio.idea.actions.core.definition.ActionStateKey
import com.zerostudio.idea.actions.core.identity.ActionContextId
import com.zerostudio.idea.actions.core.identity.ActionId
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Immutable state-store publication. */
class ActionStateSnapshot internal constructor(
    val version: Long,
    states: Map<ActionStateKey, ActionState>
) {
    val states: Map<ActionStateKey, ActionState> =
        Collections.unmodifiableMap(LinkedHashMap(states))

    operator fun get(key: ActionStateKey): ActionState? = states[key]
}

/**
 * Context-isolated state store. Older evaluation results are rejected so a slow request cannot
 * overwrite a newer state for the same action/context pair.
 */
interface ActionStateStore {
    val snapshots: StateFlow<ActionStateSnapshot>
    fun find(key: ActionStateKey): ActionState?
    fun update(key: ActionStateKey, state: ActionState): Boolean
    fun removeAction(actionId: ActionId): Int
    fun removeContext(contextId: ActionContextId): Int
    fun clear(): Int
}

/** Thread-safe in-memory implementation with immutable StateFlow publications. */
class InMemoryActionStateStore : ActionStateStore {
    private val lock = Any()
    private val entries = LinkedHashMap<ActionStateKey, ActionState>()
    private var currentVersion = 0L
    private val mutableSnapshots = MutableStateFlow(ActionStateSnapshot(0, emptyMap()))

    override val snapshots: StateFlow<ActionStateSnapshot> = mutableSnapshots.asStateFlow()

    override fun find(key: ActionStateKey): ActionState? = synchronized(lock) { entries[key] }

    override fun update(key: ActionStateKey, state: ActionState): Boolean = synchronized(lock) {
        val previous = entries[key]
        if (previous != null && state.revision <= previous.revision) return@synchronized false
        entries[key] = state
        publish()
        true
    }

    override fun removeAction(actionId: ActionId): Int = synchronized(lock) {
        val keys = entries.keys.filter { it.actionId == actionId }
        if (keys.isEmpty()) return@synchronized 0
        keys.forEach(entries::remove)
        publish()
        keys.size
    }

    override fun removeContext(contextId: ActionContextId): Int = synchronized(lock) {
        val keys = entries.keys.filter { it.contextId == contextId }
        if (keys.isEmpty()) return@synchronized 0
        keys.forEach(entries::remove)
        publish()
        keys.size
    }

    override fun clear(): Int = synchronized(lock) {
        val removed = entries.size
        if (removed == 0) return@synchronized 0
        entries.clear()
        publish()
        removed
    }

    private fun publish() {
        currentVersion = Math.incrementExact(currentVersion)
        mutableSnapshots.value = ActionStateSnapshot(currentVersion, entries)
    }
}
