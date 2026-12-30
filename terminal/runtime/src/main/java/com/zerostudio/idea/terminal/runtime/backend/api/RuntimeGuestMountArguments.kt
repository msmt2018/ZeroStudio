package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File

/**
 * Creates safe guest-side mount points and appends PRoot-compatible bind arguments.
 * Mount destinations are constrained to the selected Rootfs tree.
 */
object RuntimeGuestMountArguments {
    fun append(
        rootfsDirectory: File,
        arguments: MutableList<String>,
        mounts: List<RuntimeGuestEnvironmentMount>,
    ) {
        val root = rootfsDirectory.canonicalFile
        require(root.isDirectory) { "Guest Rootfs directory is missing: $root" }
        mounts.forEach { mount ->
            val guestPath = mount.guestPath
            require(
                guestPath.startsWith("/") &&
                    '\u0000' !in guestPath &&
                    guestPath.split('/').none { it == ".." }
            ) { "Unsafe guest mount destination: $guestPath" }

            val source = mount.source.canonicalFile
            require(source.exists() && source.canRead()) {
                "Host mount source is unavailable or unreadable: $source"
            }
            val target = File(root, guestPath.removePrefix("/")).canonicalFile
            require(target == root || target.path.startsWith(root.path + File.separator)) {
                "Guest mount destination escapes Rootfs: $guestPath"
            }
            val parent = if (source.isDirectory) target else target.parentFile
            require(parent != null) { "Guest mount destination has no parent: $guestPath" }
            if (!parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                throw IllegalStateException("Unable to create guest mount parent: $parent")
            }
            if (source.isDirectory) {
                if (!target.exists() && !target.mkdirs() && !target.isDirectory) {
                    throw IllegalStateException("Unable to create guest mount directory: $target")
                }
                require(target.isDirectory) { "Guest mount target is not a directory: $target" }
            } else if (!target.exists() && !target.createNewFile()) {
                throw IllegalStateException("Unable to create guest mount file: $target")
            }
            arguments.addAll(listOf("-b", "${source.path}:${guestPath}"))
        }
    }
}
