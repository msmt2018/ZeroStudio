package com.zerostudio.idea.actions.core.shortcut

import com.zerostudio.idea.actions.core.model.ActionId
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Immutable binding published by [ShortcutRegistry]. */
data class ShortcutBinding internal constructor(
    val actionId: ActionId,
    val shortcut: Shortcut,
    val registrationId: Long,
    val generation: Long,
)

/** Immutable point-in-time registry view. */
class ShortcutRegistrySnapshot internal constructor(
    val revision: Long,
    bindings: Collection<ShortcutBinding>,
) {
    val bindings: List<ShortcutBinding> = Collections.unmodifiableList(bindings.toList())

    /**
     * Finds the binding visible in [activeScope]. Scope ancestry is respected; sibling project,
     * editor and component bindings remain isolated.
     */
    fun resolve(strokes: List<ShortcutStroke>, activeScope: ShortcutScope): ShortcutBinding? =
        bindings.asSequence()
            .filter { it.shortcut.strokes == strokes && it.shortcut.scope.contains(activeScope) }
            .maxWithOrNull(
                compareBy<ShortcutBinding> { scopeDepth(it.shortcut.scope) }
                    .thenBy { it.shortcut.priority },
            )

    private fun scopeDepth(scope: ShortcutScope): Int =
        generateSequence(scope) { it.parent }.count()
}

/** Result of an atomic shortcut registration attempt. */
sealed interface ShortcutRegistrationResult {
    data class Registered(val handle: ShortcutRegistrationHandle, val snapshot: ShortcutRegistrySnapshot) :
        ShortcutRegistrationResult

    data class Conflicted(
        val conflicts: List<ShortcutConflict>,
        val snapshot: ShortcutRegistrySnapshot,
    ) : ShortcutRegistrationResult

    data class Duplicate(val snapshot: ShortcutRegistrySnapshot) : ShortcutRegistrationResult
}

/**
 * Thread-safe, copy-out shortcut registry.
 *
 * Registration is atomic: a binding is inserted only when no existing binding has the same key
 * sequence in an overlapping scope. Conflicts are returned to the caller; registration order never
 * silently chooses a winner. Snapshots are immutable and handles are generation-safe/idempotent.
 */
class ShortcutRegistry {
    private val lock = ReentrantReadWriteLock()
    private val bindings = LinkedHashMap<Long, ShortcutBinding>()
    private var revision = 0L
    private var nextRegistrationId = 0L
    private var nextGeneration = 0L
    private var closed = false

    fun register(actionId: ActionId, shortcut: Shortcut): ShortcutRegistrationResult = lock.write {
        check(!closed) { "ShortcutRegistry is closed" }

        val current = bindings.values.toList()
        if (current.any { it.actionId == actionId && it.shortcut == shortcut }) {
            return@write ShortcutRegistrationResult.Duplicate(snapshotLocked())
        }

        val conflicts = current.mapNotNull { existing ->
            if (shortcut.conflictsWith(existing.shortcut)) {
                ShortcutConflict(
                    requestedActionId = actionId,
                    registeredActionId = existing.actionId,
                    requestedShortcut = shortcut,
                    registeredShortcut = existing.shortcut,
                )
            } else null
        }
        if (conflicts.isNotEmpty()) {
            return@write ShortcutRegistrationResult.Conflicted(
                Collections.unmodifiableList(conflicts),
                snapshotLocked(),
            )
        }

        val registrationId = ++nextRegistrationId
        val generation = ++nextGeneration
        bindings[registrationId] = ShortcutBinding(actionId, shortcut, registrationId, generation)
        revision++
        ShortcutRegistrationResult.Registered(
            ShortcutRegistrationHandle(this, registrationId, generation),
            snapshotLocked(),
        )
    }

    fun snapshot(): ShortcutRegistrySnapshot = lock.read { snapshotLocked() }

    fun resolve(strokes: List<ShortcutStroke>, activeScope: ShortcutScope): ShortcutBinding? =
        snapshot().resolve(strokes, activeScope)

    internal fun unregister(registrationId: Long, generation: Long): Boolean = lock.write {
        if (closed) return@write false
        val current = bindings[registrationId] ?: return@write false
        if (current.generation != generation) return@write false
        bindings.remove(registrationId)
        revision++
        true
    }

    fun close() = lock.write {
        if (closed) return@write
        closed = true
        if (bindings.isNotEmpty()) {
            bindings.clear()
            revision++
        }
    }

    private fun snapshotLocked(): ShortcutRegistrySnapshot =
        ShortcutRegistrySnapshot(revision, bindings.values.toList())
}

/** Idempotent registration lease. Closing it removes only its own generation. */
class ShortcutRegistrationHandle internal constructor(
    private val registry: ShortcutRegistry,
    private val registrationId: Long,
    private val generation: Long,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            registry.unregister(registrationId, generation)
        }
    }
}
