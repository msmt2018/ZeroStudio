package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File

/**
 * Describes Android-host paths that may be exposed to a Linux guest through PRoot-style
 * user-space bind translation.
 *
 * The host process credentials and Android security policy remain authoritative.
 * This class never mounts the Android root directory and never attempts to elevate
 * the app UID or bypass DAC, SELinux or scoped-storage restrictions.
 */
object AndroidHostMounts {
    private val systemPaths = listOf(
        "/system" to true,
        "/apex" to false,
        "/odm" to false,
        "/product" to false,
        "/system_ext" to false,
        "/vendor" to false,
        "/sdcard" to false,
        "/storage" to false,
        "/dev" to false,
        "/proc" to false,
        "/sys" to false,
        "/linkerconfig/ld.config.txt" to false,
        "/linkerconfig/com.android.art/ld.config.txt" to false,
        "/plat_property_contexts" to false,
        "/property_contexts" to false,
    )

    /**
     * [appFilesDirectory] is Android Context.filesDir. Its parent is the app's
     * private data directory (Context.dataDir on supported Android versions).
     *
     * The app data directory itself is deliberately not bind-mounted onto itself:
     * files/LinuxSystem contains the active guest Rootfs. Instead, its immediate
     * children are exposed at their original absolute paths, with LinuxSystem
     * excluded. This preserves useful app-private paths without creating a
     * recursive Rootfs bind.
     */
    fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount> {
        val files = appFilesDirectory.canonicalFile
        require(files.isDirectory) { "Application files directory is missing: $files" }
        val appData = files.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Application data directory is unavailable")
        require(appData.isDirectory) { "Application data directory is missing: $appData" }

        val mounts = LinkedHashMap<String, RuntimeGuestEnvironmentMount>()

        // Compatibility alias used by the ZeroStudio development environment.
        mounts["/opt/zerostudio/app"] = RuntimeGuestEnvironmentMount(
            source = appData,
            guestPath = "/opt/zerostudio/app",
            required = false,
        )

        systemPaths.forEach { (path, required) ->
            mounts[path] = RuntimeGuestEnvironmentMount(
                source = File(path),
                guestPath = path,
                required = required,
            )
        }

        appData.listFiles()
            ?.sortedBy(File::getName)
            ?.forEach { child ->
                if (child.canonicalFile == files) {
                    // Do not bind files/ as a whole: it contains LinuxSystem/<rootfs>.
                    child.listFiles()
                        ?.asSequence()
                        ?.filterNot { it.name == "LinuxSystem" }
                        ?.sortedBy(File::getName)
                        ?.forEach { appFile ->
                            addPrivateDataMount(mounts, appFile)
                        }
                } else {
                    addPrivateDataMount(mounts, child)
                }
            }

        return mounts.values.toList()
    }

    private fun addPrivateDataMount(
        mounts: MutableMap<String, RuntimeGuestEnvironmentMount>,
        source: File,
    ) {
        val guestPath = source.absoluteFile.toPath().normalize().toString()
        if (!guestPath.startsWith("/") || guestPath == "/") return
        mounts.putIfAbsent(
            guestPath,
            RuntimeGuestEnvironmentMount(
                source = source.absoluteFile.toPath().normalize().toFile(),
                guestPath = guestPath,
                required = false,
            ),
        )
    }
}
