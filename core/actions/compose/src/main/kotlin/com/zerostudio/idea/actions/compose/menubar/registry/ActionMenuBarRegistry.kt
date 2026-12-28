package com.zerostudio.idea.actions.compose.menubar.registry

import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import java.io.Closeable
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

fun interface ActionMenuBarRegistration : Closeable {
    override fun close()
}

interface ActionMenuBarRegistry : Closeable {
    val menus: State<List<ActionMenuBarMenuDefinition>>
    fun register(definition: ActionMenuBarMenuDefinition): ActionMenuBarRegistration
    fun unregister(id: ActionMenuBarMenuId): Boolean
    fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition?
}

/** Thread-safe registry of feature-owned menu contributions with immutable Compose snapshots. */
class DefaultActionMenuBarRegistry : ActionMenuBarRegistry {
    private data class Entry(
        val token: Long,
        val sequence: Long,
        val definition: ActionMenuBarMenuDefinition,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<ActionMenuBarMenuId, Entry>()
    private val mutableMenus = mutableStateOf<List<ActionMenuBarMenuDefinition>>(emptyList())
    private var nextToken = 0L
    private var nextSequence = 0L
    private var closed = false

    override val menus: State<List<ActionMenuBarMenuDefinition>>
        get() = mutableMenus

    override fun register(definition: ActionMenuBarMenuDefinition): ActionMenuBarRegistration {
        val token: Long
        synchronized(lock) {
            check(!closed) { "ActionMenuBarRegistry is closed" }
            require(definition.id !in entries) {
                "A menu with ID '${definition.id}' is already registered"
            }
            token = Math.incrementExact(nextToken).also { nextToken = it }
            val sequence = Math.incrementExact(nextSequence).also { nextSequence = it }
            entries[definition.id] = Entry(token, sequence, definition)
            publishLocked()
        }

        val registrationClosed = AtomicBoolean(false)
        return ActionMenuBarRegistration {
            if (registrationClosed.compareAndSet(false, true)) {
                synchronized(lock) {
                    val current = entries[definition.id]
                    if (!closed && current?.token == token) {
                        entries.remove(definition.id)
                        publishLocked()
                    }
                }
            }
        }
    }

    override fun unregister(id: ActionMenuBarMenuId): Boolean = synchronized(lock) {
        if (closed || entries.remove(id) == null) {
            false
        } else {
            publishLocked()
            true
        }
    }

    override fun find(id: ActionMenuBarMenuId): ActionMenuBarMenuDefinition? =
        synchronized(lock) { entries[id]?.definition }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            entries.clear()
            publishLocked()
        }
    }

    private fun publishLocked() {
        mutableMenus.value = Collections.unmodifiableList(
            entries.values
                .sortedWith(compareBy<Entry> { it.definition.order }.thenBy { it.sequence })
                .map(Entry::definition),
        )
    }
}
