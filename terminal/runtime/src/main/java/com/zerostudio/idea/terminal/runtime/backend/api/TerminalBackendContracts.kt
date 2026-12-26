package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

enum class TerminalBackendId(
    val persistedValue: String,
    val requiresRoot: Boolean,
) {
    PROOT("proot", requiresRoot = false),
    PROROOT("proroot", requiresRoot = false),
    CHROOT("chroot", requiresRoot = true);

    companion object {
        fun fromPersistedValue(value: String): TerminalBackendId? =
            entries.firstOrNull { it.persistedValue.equals(value.trim(), ignoreCase = true) }
    }
}

data class RootfsBackendLaunchRequest(
    val sessionId: String,
    val rootfsId: String,
    val rootfsDirectory: File,
    val appFilesDirectory: File,
    val nativeLibraryDirectory: File,
    val workingDirectory: File,
    val arguments: List<String>,
    val environment: List<String>,
    val rows: Int,
    val columns: Int,
    val architecture: String = "unknown",
    val rootAccessConfirmed: Boolean = false,
    val guestCommand: List<String> = emptyList(),
    val launcherScript: File? = null,
)

data class BackendLaunchPlan(
    val backendId: TerminalBackendId,
    val executable: File,
    val arguments: List<String>,
    val environment: List<String>,
    val workingDirectory: File,
    private val cleanupAction: () -> Unit = {},
) {
    private val cleanupInvoked = AtomicBoolean(false)

    fun cleanupResources() {
        if (cleanupInvoked.compareAndSet(false, true)) cleanupAction()
    }
}

data class TerminalBackendCapabilities(
    val requiresRoot: Boolean,
    val supportsInteractiveSessions: Boolean,
    val supportsRootfsMounts: Boolean,
)

sealed class TerminalBackendException(
    val code: String,
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause) {
    class UnsupportedBackend(value: String) :
        TerminalBackendException("UNSUPPORTED_BACKEND", "Unsupported terminal backend: $value")

    class InvalidRootfs(message: String) :
        TerminalBackendException("INVALID_ROOTFS", message)

    class RuntimeUnavailable(message: String) :
        TerminalBackendException("RUNTIME_UNAVAILABLE", message)

    class InvalidArguments(message: String) :
        TerminalBackendException("INVALID_BACKEND_ARGUMENTS", message)

    class PermissionRequired(message: String) :
        TerminalBackendException("ROOT_PERMISSION_REQUIRED", message)
}

interface RootfsExecutionBackend {
    val id: TerminalBackendId
    val capabilities: TerminalBackendCapabilities

    @Throws(TerminalBackendException::class)
    fun createLaunchPlan(request: RootfsBackendLaunchRequest): BackendLaunchPlan
}

class TerminalBackendRegistry(backends: Collection<RootfsExecutionBackend>) {
    private val backendsById = backends.associateBy(RootfsExecutionBackend::id)

    init {
        require(backendsById.size == backends.size) { "Duplicate terminal backend registration" }
    }

    fun find(id: TerminalBackendId): RootfsExecutionBackend? = backendsById[id]

    fun require(id: TerminalBackendId): RootfsExecutionBackend =
        find(id) ?: throw TerminalBackendException.UnsupportedBackend(id.persistedValue)

    fun require(persistedId: String): RootfsExecutionBackend {
        val id = TerminalBackendId.fromPersistedValue(persistedId)
            ?: throw TerminalBackendException.UnsupportedBackend(persistedId)
        return require(id)
    }

    fun supportedBackends(): Set<TerminalBackendId> = backendsById.keys

    fun descriptors(): List<TerminalBackendDescriptor> = backendsById.values
        .map { backend ->
            TerminalBackendDescriptor(
                id = backend.id,
                requiresRoot = backend.capabilities.requiresRoot,
                supportsInteractiveSessions = backend.capabilities.supportsInteractiveSessions,
                supportsRootfsMounts = backend.capabilities.supportsRootfsMounts,
            )
        }
        .sortedBy { it.id.persistedValue }
}

internal fun RootfsBackendLaunchRequest.validateBase() {
    if (!sessionId.matches(Regex("[A-Za-z0-9_-]{1,80}"))) {
        throw TerminalBackendException.InvalidArguments("sessionId contains unsupported characters")
    }
    if (!rootfsId.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) || rootfsId == "." || rootfsId == "..") {
        throw TerminalBackendException.InvalidArguments("rootfsId contains unsupported path characters")
    }
    val rootfs = runCatching { rootfsDirectory.canonicalFile }.getOrElse {
        throw TerminalBackendException.InvalidRootfs("Unable to resolve Rootfs directory: ${it.message}")
    }
    if (!rootfs.isDirectory || !rootfs.canRead()) {
        throw TerminalBackendException.InvalidRootfs("Registered Rootfs is missing or unreadable: $rootfs")
    }
    if (rows !in 2..300 || columns !in 2..500) {
        throw TerminalBackendException.InvalidArguments("Terminal dimensions are outside the supported range")
    }
    if (environment.any { entry ->
            '=' !in entry ||
                entry.substringBefore('=').isBlank() ||
                !entry.substringBefore('=').matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))
        }
    ) {
        throw TerminalBackendException.InvalidArguments("Environment entries must use valid KEY=value syntax")
    }
}

internal fun RootfsBackendLaunchRequest.requireRootfsArgument() {
    val rootfs = runCatching { rootfsDirectory.canonicalPath }.getOrElse {
        throw TerminalBackendException.InvalidRootfs("Unable to canonicalize Rootfs directory")
    }
    val rootfsIndex = arguments.indexOf("-r")
    if (rootfsIndex < 0 || arguments.getOrNull(rootfsIndex + 1) != rootfs) {
        throw TerminalBackendException.InvalidArguments("Backend arguments must select the registered Rootfs using -r")
    }
    if (arguments.drop(rootfsIndex + 2).contains("-r")) {
        throw TerminalBackendException.InvalidArguments("Multiple Rootfs selectors are not allowed")
    }
}
