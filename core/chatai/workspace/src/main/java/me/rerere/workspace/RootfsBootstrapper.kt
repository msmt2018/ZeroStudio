package me.rerere.workspace

import java.io.File
import me.rerere.workspace.rootfs.bootstrap.RootfsBootstrapperRegistry

/**
 * Selects the distribution-specific bootstrap implementation after extraction.
 * The guest owns its glibc, loader and package database; host Bionic libraries
 * are never copied into the guest filesystem.
 */
class RootfsBootstrapper(
    private val manager: WorkspaceManager,
) {
    fun initialize(
        root: String,
        linuxDir: File,
        onProgress: (RootfsInstallProgress) -> Unit = {},
    ) {
        val osRelease = File(linuxDir, "etc/os-release")
        if (!osRelease.isFile) return
        val values = osRelease.readLines().mapNotNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) null
            else line.substring(0, separator).trim() to line.substring(separator + 1).trim().trim('"', '\'')
        }.toMap()
        val id = values["ID"]?.lowercase() ?: return
        val bootstrapper = RootfsBootstrapperRegistry().resolve(values)
            ?: throw IllegalArgumentException("Unsupported Rootfs distribution for bootstrap: $id")

        onProgress(
            RootfsInstallProgress(
                stage = RootfsInstallStage.INITIALIZING,
                currentEntry = "Initializing $id package ecosystem and guest glibc",
            )
        )

        val script = File(manager.filesDir(root), BOOTSTRAP_SCRIPT_NAME)
        script.parentFile?.let { directory ->
            check(directory.isDirectory || directory.mkdirs()) { "Unable to create bootstrap script directory" }
        }
        script.writeText(bootstrapper.bootstrapScript())
        try {
            val result = manager.executeCommand(
                root = root,
                command = "sh /workspace/$BOOTSTRAP_SCRIPT_NAME",
                cwd = "",
                timeoutMillis = BOOTSTRAP_TIMEOUT_MS,
            )
            if (result.exitCode != 0) {
                val detail = listOf(result.stdout, result.stderr)
                    .filter { it.isNotBlank() }
                    .joinToString("\n")
                    .take(MAX_ERROR_CHARS)
                throw IllegalStateException(
                    "$id Rootfs bootstrap failed (exit ${result.exitCode})" +
                        if (detail.isBlank()) "" else ":\n$detail"
                )
            }
        } finally {
            script.delete()
        }
    }

    private companion object {
        private const val BOOTSTRAP_SCRIPT_NAME = ".zerostudio-rootfs-bootstrap.sh"
        private const val BOOTSTRAP_TIMEOUT_MS = 45 * 60 * 1000L
        private const val MAX_ERROR_CHARS = 12 * 1024
    }
}
