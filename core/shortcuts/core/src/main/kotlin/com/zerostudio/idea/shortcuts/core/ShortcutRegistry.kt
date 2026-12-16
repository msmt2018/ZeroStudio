package com.zerostudio.idea.shortcuts.core

import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

data class ShortcutBinding internal constructor(
    val commandId: ShortcutCommandId,
    val shortcut: Shortcut,
    val registrationId: Long,
    val generation: Long,
)

class ShortcutRegistrySnapshot internal constructor(val revision: Long, bindings: Collection<ShortcutBinding>) {
    val bindings: List<ShortcutBinding> = Collections.unmodifiableList(bindings.toList())
    fun resolve(strokes: List<ShortcutStroke>, activeScope: ShortcutScope): ShortcutBinding? =
        bindings.asSequence().filter { it.shortcut.strokes == strokes && it.shortcut.scope.contains(activeScope) }
            .maxWithOrNull(compareBy<ShortcutBinding> { generateSequence(it.shortcut.scope) { s -> s.parent }.count() }
                .thenBy { it.shortcut.priority }.thenBy { it.commandId.value }.thenBy { it.registrationId })
}

sealed interface ShortcutRegistrationResult {
    data class Registered(
        val handle: ShortcutRegistrationHandle,
        val snapshot: ShortcutRegistrySnapshot,
        /** Prefix-shadow warnings are non-fatal because the sequence resolver defers the shorter binding. */
        val warnings: List<ShortcutConflictReport> = emptyList(),
    ) : ShortcutRegistrationResult
    data class Conflicted(val conflicts: List<ShortcutConflict>, val snapshot: ShortcutRegistrySnapshot) : ShortcutRegistrationResult
    data class Duplicate(val snapshot: ShortcutRegistrySnapshot) : ShortcutRegistrationResult
}

class ShortcutRegistry {
    private val lock = ReentrantReadWriteLock()
    private val bindings = LinkedHashMap<Long, ShortcutBinding>()
    private var revision = 0L
    private var nextId = 0L
    private var generation = 0L
    private var closed = false

    fun register(commandId: ShortcutCommandId, shortcut: Shortcut): ShortcutRegistrationResult = lock.write {
        check(!closed) { "ShortcutRegistry is closed" }
        val current = bindings.values.toList()
        if (current.any { it.commandId == commandId && it.shortcut == shortcut }) {
            return@write ShortcutRegistrationResult.Duplicate(snapshotLocked())
        }
        val conflicts = current.mapNotNull { existing ->
            if (shortcut.conflictsWith(existing.shortcut)) ShortcutConflict(commandId, existing.commandId, shortcut, existing.shortcut)
            else null
        }
        if (conflicts.isNotEmpty()) return@write ShortcutRegistrationResult.Conflicted(
            Collections.unmodifiableList(conflicts), snapshotLocked(),
        )
        val id = ++nextId
        val gen = ++generation
        bindings[id] = ShortcutBinding(commandId, shortcut, id, gen)
        revision++
        val snapshot = snapshotLocked()
        val warnings = ShortcutConflictDetector().detect(snapshot).filter { report ->
            (report.firstCommandId == commandId && report.first == shortcut) ||
                (report.secondCommandId == commandId && report.second == shortcut)
        }
        ShortcutRegistrationResult.Registered(
            ShortcutRegistrationHandle(this, id, gen), snapshot, Collections.unmodifiableList(warnings),
        )
    }

    fun snapshot(): ShortcutRegistrySnapshot = lock.read { snapshotLocked() }
    fun auditConflicts(): List<ShortcutConflictReport> = ShortcutConflictDetector().detect(snapshot())
    fun resolve(strokes: List<ShortcutStroke>, activeScope: ShortcutScope) = snapshot().resolve(strokes, activeScope)
    internal fun unregister(id: Long, gen: Long): Boolean = lock.write {
        if (closed) return@write false
        val current = bindings[id] ?: return@write false
        if (current.generation != gen) return@write false
        bindings.remove(id); revision++; true
    }
    fun close() = lock.write {
        if (!closed) { closed = true; if (bindings.isNotEmpty()) { bindings.clear(); revision++ } }
    }
    private fun snapshotLocked() = ShortcutRegistrySnapshot(revision, bindings.values.toList())
}

class ShortcutRegistrationHandle internal constructor(
    private val registry: ShortcutRegistry,
    private val id: Long,
    private val generation: Long,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    override fun close() { if (closed.compareAndSet(false, true)) registry.unregister(id, generation) }
}
