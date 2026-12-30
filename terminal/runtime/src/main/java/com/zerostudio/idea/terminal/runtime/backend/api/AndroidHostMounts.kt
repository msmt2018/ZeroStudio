package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File

/**
 * Exposes the Android host filesystem without replacing the Linux guest root.
 *
 * The host root is reachable at /android-host. The current application's private
 * data directory is additionally reachable at /opt/zerostudio/app. Android
 * system/runtime paths are mapped to their conventional guest paths when present.
 * These are path translations only; Android DAC, SELinux and storage permissions
 * remain authoritative.
 */
object AndroidHostMounts {
    private val conventionalPaths = listOf(
        "/apex",
        "/odm",
        "/product",
        "/system",
        "/system_ext",
        "/vendor",
        "/linkerconfig/ld.config.txt",
        "/linkerconfig/com.android.art/ld.config.txt",
        "/plat_property_contexts",
        "/property_contexts",
        "/dev",
        "/proc",
        "/sys",
        "/sdcard",
        "/storage",
    )

    fun prepare(appFilesDirectory: File): List<RuntimeGuestEnvironmentMount> {
        val files = appFilesDirectory.canonicalFile
        require(files.isDirectory) { "Application files directory is missing: $files" }
        val appData = files.parentFile?.canonicalFile
            ?: throw IllegalArgumentException("Application data directory is unavailable")
        require(appData.isDirectory) { "Application data directory is missing: $appData" }

        val mounts = LinkedHashMap<String, RuntimeGuestEnvironmentMount>()
        val hostRoot = File("/").canonicalFile
        mounts["/android-host"] = RuntimeGuestEnvironmentMount(hostRoot, "/android-host")
        mounts["/opt/zerostudio/app"] = RuntimeGuestEnvironmentMount(appData, "/opt/zerostudio/app")

        conventionalPaths.forEach { path ->
            val source = File(path)
            if (source.exists() && source.canRead()) {
                val canonical = source.canonicalFile
                mounts[path] = RuntimeGuestEnvironmentMount(canonical, path)
            }
        }
        return mounts.values.toList()
    }
}
