package com.zerostudio.idea.terminal.runtime.backend.api

/**
 * Pluggable guest environment contributor so IDE, embedded mini-PTY and CI workers
 * can supply their own environment profiles without modifying runtime backends.
 */
fun interface GuestEnvProvider {
    fun provide(rootfsId: String, backendId: TerminalBackendId, isRootUser: Boolean): Map<String, String>
}

object EmptyGuestEnvProvider : GuestEnvProvider {
    override fun provide(
        rootfsId: String,
        backendId: TerminalBackendId,
        isRootUser: Boolean,
    ): Map<String, String> = emptyMap()
}

class CompositeGuestEnvProvider(
    private val providers: List<GuestEnvProvider>,
) : GuestEnvProvider {
    override fun provide(
        rootfsId: String,
        backendId: TerminalBackendId,
        isRootUser: Boolean,
    ): Map<String, String> = linkedMapOf<String, String>().apply {
        providers.forEach { putAll(it.provide(rootfsId, backendId, isRootUser)) }
    }
}