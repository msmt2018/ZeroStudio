package com.zerostudio.idea.terminal.runtime.backend.api

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A user-space bind mapping from an Android-host path to a path inside the Linux guest.
 *
 * [required] controls startup policy only. It does not grant permissions or change
 * ownership: the PRoot/PRORoot process continues to run with the Android app UID,
 * primary GID and supplementary groups supplied by the operating system.
 */
data class RuntimeGuestEnvironmentMount(
    val source: File,
    val guestPath: String,
    val required: Boolean = true,
)

/**
 * Maps only the IDE toolchain directories into a guest-visible shared prefix.
 *
 * Never bind the whole app data directory here: LinuxSystem contains the selected
 * Rootfs itself, so doing so would expose a nested copy of the guest Rootfs.
 */
object RuntimeGuestEnvironmentMounts {
    fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount> {
        val files = appFilesDirectory.canonicalFile
        require(files.isDirectory) { "Application files directory is missing: $files" }
        val appPrefix = files.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Application prefix directory is unavailable")
        require(appPrefix.isDirectory) { "Application prefix directory is missing: $appPrefix" }

        val developmentEnvironment = File(appPrefix, "dev-environment")
        ensureDirectory(developmentEnvironment, appPrefix)
        listOf("bin", "android-sdk", "sdkman", "rustup", "cargo", "env.d").forEach { name ->
            ensureDirectory(File(developmentEnvironment, name), developmentEnvironment)
        }
        ensureActivationScript(developmentEnvironment)
        val definitions = listOf(
            File(files, "usr") to "prefix/usr",
            File(files, "home") to "prefix/home",
            File(files, "realm-dbs") to "prefix/realm-dbs",
            File(appPrefix, "local") to "local",
        )

        return definitions.map { (source, relativeTarget) ->
            ensureDirectory(source, if (source.path.startsWith(files.path + File.separator)) files else appPrefix)
            val target = File(developmentEnvironment, relativeTarget)
            ensureDirectory(target, developmentEnvironment)
            RuntimeGuestEnvironmentMount(
                source = source.canonicalFile,
                guestPath = "/opt/zerostudio/$relativeTarget",
            )
        }
    }

    /**
     * Installs or upgrades only scripts carrying a ZeroStudio-managed marker.
     * User-owned activate.sh files are never overwritten.
     *
     * The generated script must treat an empty env.d directory as a successful
     * no-op. A failed sourced environment file must still fail the bootstrap.
     */
    private fun ensureActivationScript(directory: File) {
        val target = File(directory, "activate.sh")
        require(!Files.isSymbolicLink(target.toPath())) {
            "Guest environment activation script must not be a symbolic link: $target"
        }

        val existingIsManaged = target.isFile && isManagedActivationScript(target)
        if (target.exists() && !existingIsManaged) return

        val temporary = File.createTempFile("zerostudio-activate-", ".tmp", directory)
        try {
            temporary.writeText(
                listOf(
                    ACTIVATION_MARKER,
                    "# Shared ZeroStudio development environment mounted at /opt/zerostudio.",
                    "export ZEROSTUDIO_DEV_HOME=/opt/zerostudio",
                    "export ANDROID_HOME=\"\u0024{ANDROID_HOME:-/opt/zerostudio/android-sdk}\"",
                    "export ANDROID_SDK_ROOT=\"\u0024{ANDROID_SDK_ROOT:-\u0024ANDROID_HOME}\"",
                    "export SDKMAN_DIR=\"\u0024{SDKMAN_DIR:-/opt/zerostudio/sdkman}\"",
                    "export CARGO_HOME=\"\u0024{CARGO_HOME:-/opt/zerostudio/cargo}\"",
                    "export RUSTUP_HOME=\"\u0024{RUSTUP_HOME:-/opt/zerostudio/rustup}\"",
                    "[ -d \"\u0024ANDROID_HOME/cmdline-tools/latest/bin\" ] && PATH=\"\u0024ANDROID_HOME/cmdline-tools/latest/bin:\u0024PATH\"",
                    "[ -d \"\u0024ANDROID_HOME/platform-tools\" ] && PATH=\"\u0024ANDROID_HOME/platform-tools:\u0024PATH\"",
                    "[ -d \"\u0024CARGO_HOME/bin\" ] && PATH=\"\u0024CARGO_HOME/bin:\u0024PATH\"",
                    "[ -d /opt/zerostudio/bin ] && PATH=\"/opt/zerostudio/bin:\u0024PATH\"",
                    "export PATH",
                    "if [ -d /opt/zerostudio/env.d ]; then",
                    "  for env_file in /opt/zerostudio/env.d/*.sh; do",
                    "    if [ -f \"\u0024env_file\" ]; then",
                    "      . \"\u0024env_file\"",
                    "    fi",
                    "  done",
                    "fi",
                    "",
                ).joinToString("\n"),
                Charsets.UTF_8,
            )
            installActivationScript(temporary, target, replaceExisting = existingIsManaged)
        } finally {
            temporary.delete()
        }
    }

    private fun isManagedActivationScript(file: File): Boolean =
        runCatching {
            file.bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLine() in setOf(ACTIVATION_MARKER, LEGACY_ACTIVATION_MARKER)
            }
        }.getOrDefault(false)

    private fun installActivationScript(temporary: File, target: File, replaceExisting: Boolean) {
        val options = if (replaceExisting) {
            arrayOf(
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } else {
            arrayOf(StandardCopyOption.ATOMIC_MOVE)
        }
        try {
            Files.move(temporary.toPath(), target.toPath(), *options)
        } catch (_: java.nio.file.FileAlreadyExistsException) {
            // Another session initialized the shared environment first.
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            try {
                if (replaceExisting) {
                    Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } else {
                    Files.move(temporary.toPath(), target.toPath())
                }
            } catch (_: java.nio.file.FileAlreadyExistsException) {
                // Another session initialized the shared environment first.
            }
        }
    }

    private fun ensureDirectory(directory: File, parent: File) {
        if (directory.isSymbolicLink()) {
            throw IllegalStateException("Guest environment directory must not be a symbolic link: $directory")
        }
        if (!directory.exists() && !directory.mkdirs() && !directory.isDirectory) {
            throw IllegalStateException("Unable to create guest environment directory: $directory")
        }
        val canonicalParent = parent.canonicalFile
        val canonicalDirectory = directory.canonicalFile
        if (canonicalDirectory != canonicalParent &&
            !canonicalDirectory.path.startsWith(canonicalParent.path + File.separator)
        ) {
            throw IllegalStateException("Guest environment directory escapes its owner: $directory")
        }
        check(canonicalDirectory.isDirectory) {
            "Guest environment path is not a directory: $canonicalDirectory"
        }
    }

    private fun File.isSymbolicLink(): Boolean = runCatching {
        val stat = Os.lstat(absolutePath)
        (stat.st_mode and OsConstants.S_IFMT) == OsConstants.S_IFLNK
    }.getOrDefault(false)

    private const val ACTIVATION_MARKER = "# ZeroStudio-managed activation script; schema=2"
    private const val LEGACY_ACTIVATION_MARKER =
        "# Shared ZeroStudio development environment mounted at /opt/zerostudio."
}
