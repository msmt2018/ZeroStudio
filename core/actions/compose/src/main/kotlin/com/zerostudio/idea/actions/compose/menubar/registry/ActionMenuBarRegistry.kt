package com.zerostudio.idea.actions.compose.menubar.registry

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

fun interface ActionMenuBarRegistration : Closeable {
    override fun close()
}

interface ActionMenuBarRegistry : Closeable {
    val menus: State<List<ActionMenuBarMenuDefinition>>

    fun register(definition: ActionMenuBarMenuDefinition): ActionMenuBarRegistration
    fun unregister(id: ActionMenuBarMenuId): Boolean
    fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition?

    override fun close()
}

/**
 * Thread-safe registry with deterministic order and token-safe registration handles.
 * Closing one feature registration can never remove a later contribution with the same ID.
 */
class DefaultActionMenuBarRegistry : ActionMenuBarRegistry {
    private data class Registered(
        val token: Long,
        val sequence: Long,
        val definition: ActionMenuBarMenuDefinition,
    )

    private val lock = Any()
    private val state = mutableStateOf<List<ActionMenuBarMenuDefinition>>(emptyList())
    private val registered = LinkedHashMap<ActionMenuBarMenuId, Registered>()
    private var nextToken = 0L
    private var nextSequence = 0L
    private var closed = false

    override val menus: State<List<ActionMenuBarMenuDefinition>>
        get() = state

    override fun register(definition: ActionMenuBarMenuDefinition): ActionMenuBarRegistration {
        val token: Long
        synchronized(lock) {
            check(!closed) { "ActionMenuBarRegistry is closed" }
            check(definition.id !in registered) { "Menu already registered: ${definition.id}" }
            token = ++nextToken
            registered[definition.id] = Registered(token, ++nextSequence, definition)
            publishLocked()
        }

        val handleClosed = AtomicBoolean(false)
        return ActionMenuBarRegistration {
            if (handleClosed.compareAndSet(false, true)) {
                unregisterToken(definition.id, token)
            }
        }
    }

    override fun unregister(id: ActionMenuBarMenuId): Boolean = synchronized(lock) {
        check(!closed) { "ActionMenuBarRegistry is closed" }
        val removed = registered.remove(id) != null
        if (removed) publishLocked()
        removed
    }

    override fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition? =
        synchronized(lock) { registered[id]?.definition }

    private fun unregisterToken(id: ActionMenuBarMenuId, token: Long) {
        synchronized(lock) {
            if (closed) return
            val current = registered[id] ?: return
            if (current.token != token) return
            registered.remove(id)
            publishLocked()
        }
    }

    private fun publishLocked() {
        state.value = registered.values
            .sortedWith(compareBy<Registered> { it.definition.order }.thenBy { it.sequence })
            .map(Registered::definition)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            registered.clear()
            state.value = emptyList()
        }
    }
}
