package com.zerostudio.idea.editor.api

import android.view.KeyEvent
import com.zerostudio.idea.shortcuts.android.AndroidShortcutKeyMapper
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutBinding
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.shortcuts.core.ShortcutConflict
import com.zerostudio.idea.shortcuts.core.ShortcutInputEvent
import com.zerostudio.idea.shortcuts.core.ShortcutRegistry
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrationResult
import com.zerostudio.idea.shortcuts.core.ShortcutScope
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceMatch
import com.zerostudio.idea.shortcuts.core.ShortcutSequenceResolver
import com.zerostudio.idea.shortcuts.core.ShortcutStroke
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A command owned by one ZeroEditor instance. Shortcut definitions and resolution are delegated
 * to core/shortcuts; this class only adapts command availability and execution.
 */
class ZeroEditorCommand(
    val id: String,
    val isEnabled: () -> Boolean = { true },
    val isVisible: () -> Boolean = { true },
    val execute: () -> Unit,
) {
    init {
        require(id.isNotBlank()) { "Command id must not be blank" }
    }
}

data class ZeroEditorCommandAvailability(
    val isRegistered: Boolean,
    val isEnabled: Boolean,
    val isVisible: Boolean,
) {
    val canInvoke: Boolean
        get() = isRegistered && isEnabled && isVisible

    companion object {
        val UNREGISTERED = ZeroEditorCommandAvailability(false, false, false)
    }
}

sealed interface ZeroEditorShortcutRegistrationResult {
    data class Registered(
        val handle: ZeroEditorShortcutRegistrationHandle,
        val warnings: List<com.zerostudio.idea.shortcuts.core.ShortcutConflictReport>,
    ) : ZeroEditorShortcutRegistrationResult

    data class Conflicted(
        val conflicts: List<ShortcutConflict>,
    ) : ZeroEditorShortcutRegistrationResult

    data object Duplicate : ZeroEditorShortcutRegistrationResult
    data object CommandMissing : ZeroEditorShortcutRegistrationResult
}

/** Idempotent command-owned wrapper around the core shortcut registration handle. */
class ZeroEditorShortcutRegistrationHandle internal constructor(
    private val closeAction: () -> Unit,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    override fun close() {
        if (closed.compareAndSet(false, true)) closeAction()
    }
}

/**
 * Editor-instance command adapter over the shared ZeroStudio shortcut infrastructure.
 *
 * It does not own keymap persistence, keyboard-layout configuration or global shortcuts. The host
 * supplies the active ShortcutScope and decides whether an Android event should be offered here
 * after Sora has had the opportunity to process its native editing shortcuts.
 */
class ZeroEditorCommandRegistry : AutoCloseable {

    private val lock = Any()
    private val commands = LinkedHashMap<ShortcutCommandId, ZeroEditorCommand>()
    private val commandRegistrations =
        LinkedHashMap<ShortcutCommandId, MutableSet<ZeroEditorShortcutRegistrationHandle>>()
    private val shortcutRegistry = ShortcutRegistry()
    private val sequenceResolver = ShortcutSequenceResolver()

    @Volatile
    private var closed = false

    val isClosed: Boolean
        get() = closed

    val size: Int
        get() = synchronized(lock) { commands.size }

    fun register(command: ZeroEditorCommand): Boolean = synchronized(lock) {
        if (closed) return@synchronized false
        val id = ShortcutCommandId(command.id)
        if (commands.containsKey(id)) return@synchronized false
        commands[id] = command
        true
    }

    fun unregister(commandId: String): Boolean {
        val id = ShortcutCommandId(commandId)
        val registrations = synchronized(lock) {
            if (closed) return false
            if (commands.remove(id) == null) return false
            commandRegistrations.remove(id)?.toList().orEmpty()
        }
        registrations.forEach(AutoCloseable::close)
        return true
    }

    fun availability(commandId: String): ZeroEditorCommandAvailability {
        val command = synchronized(lock) {
            if (closed) null else commands[ShortcutCommandId(commandId)]
        } ?: return ZeroEditorCommandAvailability.UNREGISTERED

        return ZeroEditorCommandAvailability(
            isRegistered = true,
            isEnabled = command.isEnabled(),
            isVisible = command.isVisible(),
        )
    }

    fun invoke(commandId: String): Boolean {
        val command = synchronized(lock) {
            if (closed) null else commands[ShortcutCommandId(commandId)]
        } ?: return false

        if (!command.isVisible() || !command.isEnabled()) return false
        command.execute()
        return true
    }

    /**
     * Registers a shortcut using the shared scope-aware registry. Exact collisions are rejected
     * atomically by core/shortcuts; prefix-shadow warnings are preserved for host UI/auditing.
     */
    fun registerShortcut(
        commandId: String,
        shortcut: Shortcut,
    ): ZeroEditorShortcutRegistrationResult {
        val id = ShortcutCommandId(commandId)
        synchronized(lock) {
            if (closed) return ZeroEditorShortcutRegistrationResult.CommandMissing
            if (!commands.containsKey(id)) return ZeroEditorShortcutRegistrationResult.CommandMissing

            return when (val result = shortcutRegistry.register(id, shortcut)) {
                is ShortcutRegistrationResult.Registered -> {
                    lateinit var handle: ZeroEditorShortcutRegistrationHandle
                    handle = ZeroEditorShortcutRegistrationHandle {
                        synchronized(lock) {
                            commandRegistrations[id]?.let { registrations ->
                                registrations.remove(handle)
                                if (registrations.isEmpty()) commandRegistrations.remove(id)
                            }
                        }
                        result.handle.close()
                    }
                    commandRegistrations.getOrPut(id) { LinkedHashSet() }.add(handle)
                    ZeroEditorShortcutRegistrationResult.Registered(handle, result.warnings)
                }
                is ShortcutRegistrationResult.Conflicted ->
                    ZeroEditorShortcutRegistrationResult.Conflicted(result.conflicts)
                is ShortcutRegistrationResult.Duplicate ->
                    ZeroEditorShortcutRegistrationResult.Duplicate
            }
        }
    }

    /** Immutable shared-registry view for shortcut settings and diagnostic UI. */
    fun shortcutSnapshot() = shortcutRegistry.snapshot()

    /** Reports exact and prefix conflicts across all registered scopes. */
    fun auditShortcutConflicts() = shortcutRegistry.auditConflicts()

    fun resolveSequence(
        strokes: List<ShortcutStroke>,
        activeScope: ShortcutScope,
    ): ShortcutSequenceMatch {
        if (closed) return ShortcutSequenceMatch.NoMatch
        return sequenceResolver.resolve(shortcutRegistry.snapshot(), strokes, activeScope)
    }

    /**
     * Executes only an unambiguous complete sequence. Prefix and deferred matches must remain
     * pending in the host sequence handler until another stroke or its timeout is resolved.
     */
    fun dispatch(
        strokes: List<ShortcutStroke>,
        activeScope: ShortcutScope,
    ): Boolean {
        val match = resolveSequence(strokes, activeScope)
        return match is ShortcutSequenceMatch.Complete && invoke(match.binding)
    }

    fun dispatch(event: KeyEvent, activeScope: ShortcutScope): Boolean {
        val stroke = AndroidShortcutKeyMapper.map(event) ?: return false
        return dispatch(listOf(stroke), activeScope)
    }

    fun inputEvent(event: KeyEvent): ShortcutInputEvent? =
        AndroidShortcutKeyMapper.mapInput(event)

    fun invoke(binding: ShortcutBinding): Boolean {
        if (closed) return false
        val current = shortcutRegistry.snapshot().bindings.any {
            it.registrationId == binding.registrationId &&
                it.generation == binding.generation &&
                it.commandId == binding.commandId &&
                it.shortcut == binding.shortcut
        }
        if (!current) return false
        return invoke(binding.commandId.value)
    }

    override fun close() {
        val registrations = synchronized(lock) {
            if (closed) return
            closed = true
            val handles = commandRegistrations.values.flatMap { it }.distinct()
            commandRegistrations.clear()
            commands.clear()
            handles
        }
        registrations.forEach(AutoCloseable::close)
        shortcutRegistry.close()
    }
}
