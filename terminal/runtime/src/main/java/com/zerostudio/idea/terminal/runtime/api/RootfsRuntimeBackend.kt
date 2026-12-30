package com.zerostudio.idea.terminal.runtime.api

import com.zerostudio.idea.terminal.runtime.backend.api.TerminalBackendId

/**
 * Stable Rootfs runtime choices exposed to onboarding and application UI.
 *
 * Persisted identifiers are sourced from the runtime backend contract so the
 * UI cannot drift from the backends registered by TerminalSessionService.
 */
enum class RootfsRuntimeBackend(
    private val backendId: TerminalBackendId,
) {
    PROOT(TerminalBackendId.PROOT),
    PROROOT(TerminalBackendId.PROROOT),
    CHROOT(TerminalBackendId.CHROOT);

    val id: String
        get() = backendId.persistedValue

    val requiresRoot: Boolean
        get() = backendId.requiresRoot

    companion object {
        fun available(): List<RootfsRuntimeBackend> =
            entries.filter { backend -> TerminalBackendId.fromPersistedValue(backend.id) != null }

        fun resolve(value: String?): RootfsRuntimeBackend =
            available().firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) } ?: PROOT
    }
}
