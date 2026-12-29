package com.zerostudio.idea.terminal.runtime.backend.api

import android.system.Os
import android.system.OsConstants
import java.io.File

data class RuntimeGuestEnvironmentMount(
    val source: File,
    val guestPath: String,
)

/**
 * Maps only the IDE toolchain directories into a guest-visible shared prefix.
 *
 * Never bind the whole app data directory: LinuxSystem contains the selected
 * Rootfs itself, so doing so would expose a recursively nested copy of the guest.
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
}
