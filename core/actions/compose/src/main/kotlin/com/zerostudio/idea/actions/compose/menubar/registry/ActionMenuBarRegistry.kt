package com.zerostudio.idea.actions.compose.menubar.registry

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** A handle that removes only the contribution created by its registration. */
fun interface ActionMenuBarRegistration : Closeable {
    override fun close()
}

/**
 * Aggregates independent feature contributions into a stable, ordered menu snapshot.
 *
 * Implementations reject duplicate IDs rather than silently replacing another feature's menu.
 */
interface ActionMenuBarRegistry : Closeable {
    val menus: State<List<ActionMenuBarMenuDefinition>>

    fun register(definition: ActionMenuBarMenuDefinition): ActionMenuBarRegistration

    fun unregister(id: ActionMenuBarMenuId): Boolean

    fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition?

    override fun close()
}

/**
 * Thread-safe registry with deterministic ordering and token-safe registration disposal.
 *
 * Ordering is by definition.order, then by registration sequence. Closing a stale registration
 * cannot remove a later contribution that happens to reuse the same ID.
 */
class DefaultActionMenuBarRegistry : ActionMenuBarRegistry {
    private data class Entry(
        val token: Long,
        val sequence: Long,
        val definition: ActionMenuBarMenuDefinition,
    )

    private val lock = Any()
    private val state = mutableStateOf<List<ActionMenuBarMenuDefinition>>(emptyList())
    private val entries = LinkedHashMap<ActionMenuBarMenuId, Entry>()
    private var nextToken = 0L
    private var nextSequence = 0L
    private var closed = false

    override val menus: State<List<ActionMenuBarMenuDefinition>>
        get() = state

    override fun register(
        definition: ActionMenuBarMenuDefinition,
    ): ActionMenuBarRegistration {
        val token: Long
        synchronized(lock) {
            check(!closed) { "ActionMenuBarRegistry is closed" }
            check(definition.id !in entries) {
                "Menu already registered: ${definition.id}"
            }
            token = Math.incrementExact(nextToken)
            nextToken = token
            nextSequence = Math.incrementExact(nextSequence)
            entries[definition.id] = Entry(
                token = token,
                sequence = nextSequence,
                definition = definition,
            )
            publishLocked()
        }

        val registrationClosed = AtomicBoolean(false)
        return ActionMenuBarRegistration {
            if (registrationClosed.compareAndSet(false, true)) {
                unregisterToken(definition.id, token)
            }
        }
    }

    override fun unregister(id: ActionMenuBarMenuId): Boolean = synchronized(lock) {
        check(!closed) { "ActionMenuBarRegistry is closed" }
        val removed = entries.remove(id) != null
        if (removed) publishLocked()
        removed
    }

    override fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition? =
        synchronized(lock) { entries[id]?.definition }

    private fun unregisterToken(id: ActionMenuBarMenuId, token: Long) {
        synchronized(lock) {
            if (closed) return
            val current = entries[id] ?: return
            if (current.token != token) return
            entries.remove(id)
            publishLocked()
        }
    }

    private fun publishLocked() {
        state.value = entries.values
            .sortedWith(
                compareBy<Entry> { it.definition.order }
                    .thenBy { it.sequence },
            )
            .map(Entry::definition)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            entries.clear()
            state.value = emptyList()
        }
    }
}
