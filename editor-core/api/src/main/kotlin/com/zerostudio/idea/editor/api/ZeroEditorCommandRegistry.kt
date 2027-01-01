package com.zerostudio.idea.editor.api

/**
 * A command owned by one editor instance. Global IDE commands and their persistence are outside
 * this registry; a host may bridge an editor-local command to its application command system.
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
        val UNREGISTERED = ZeroEditorCommandAvailability(
            isRegistered = false,
            isEnabled = false,
            isVisible = false,
        )
    }
}

/**
 * Thread-safe, editor-scoped command and keybinding registry.
 *
 * Command predicates and callbacks are evaluated outside the registry lock. The registry never
 * installs a View key listener or overrides Sora's onKeyDown implementation.
 */
class ZeroEditorCommandRegistry : AutoCloseable {

    private data class Entry(
        val command: ZeroEditorCommand,
        val keyBinding: ZeroEditorKeyBinding?,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>()
    private val bindings = LinkedHashMap<ZeroEditorKeyBinding, String>()

    @Volatile
    private var closed = false

    val isClosed: Boolean
        get() = closed

    val size: Int
        get() = synchronized(lock) { entries.size }

    /**
     * Registers a command. Duplicate IDs and keybinding conflicts are rejected without replacing
     * the existing registration.
     */
    fun register(
        command: ZeroEditorCommand,
        keyBinding: ZeroEditorKeyBinding? = null,
    ): Boolean = synchronized(lock) {
        if (closed || entries.containsKey(command.id)) return@synchronized false
        if (keyBinding != null && bindings.containsKey(keyBinding)) return@synchronized false

        entries[command.id] = Entry(command, keyBinding)
        if (keyBinding != null) bindings[keyBinding] = command.id
        true
    }

    /**
     * Removes a command and its keybinding. Removing an unknown ID is a no-op.
     */
    fun unregister(commandId: String): Boolean = synchronized(lock) {
        val removed = entries.remove(commandId) ?: return@synchronized false
        removed.keyBinding?.let(bindings::remove)
        true
    }

    fun availability(commandId: String): ZeroEditorCommandAvailability {
        val command = synchronized(lock) {
            if (closed) null else entries[commandId]?.command
        } ?: return ZeroEditorCommandAvailability.UNREGISTERED

        return ZeroEditorCommandAvailability(
            isRegistered = true,
            isEnabled = command.isEnabled(),
            isVisible = command.isVisible(),
        )
    }

    /**
     * Invokes a visible and enabled command. Returns false when the command is absent, disabled,
     * hidden, or the registry has been closed.
     */
    fun invoke(commandId: String): Boolean {
        val command = synchronized(lock) {
            if (closed) null else entries[commandId]?.command
        } ?: return false

        if (!command.isVisible() || !command.isEnabled()) return false
        command.execute()
        return true
    }

    /**
     * Resolves an exact key chord and invokes its command. The host controls event routing and
     * should call this only after deciding that the event is not reserved for Sora's native input.
     */
    fun dispatchKey(keyCode: Int, metaState: Int): Boolean {
        val commandId = synchronized(lock) {
            if (closed) return@synchronized null
            bindings.entries.firstOrNull { (binding, _) ->
                binding.matches(keyCode, metaState)
            }?.value
        } ?: return false

        return invoke(commandId)
    }

    fun keyBindingFor(commandId: String): ZeroEditorKeyBinding? = synchronized(lock) {
        if (closed) null else entries[commandId]?.keyBinding
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            entries.clear()
            bindings.clear()
        }
    }
}
