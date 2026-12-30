package com.zerostudio.idea.terminal.runtime.backend.api

import java.io.File

/**
 * Appends user-space bind arguments understood by both the bundled PRoot and PRORoot
 * backends. No kernel mount syscall, UID/GID rewrite or privilege escalation occurs.
 *
 * Guest destinations are constrained to the selected Rootfs tree. The source path
 * is kept lexically absolute rather than canonicalized so Android mount aliases such
 * as /system or /sdcard are not accidentally rewritten to their symlink targets.
 */
object RuntimeGuestMountArguments {
    data class SkippedMount(
        val sourcePath: String,
        val guestPath: String,
        val reason: String,
    )

    data class AppendReport(
        val mountedGuestPaths: List<String>,
        val skippedMounts: List<SkippedMount>,
    )

    fun append(
        rootfsDirectory: File,
        arguments: MutableList<String>,
        mounts: List<RuntimeGuestEnvironmentMount>,
    ): AppendReport {
        val root = rootfsDirectory.canonicalFile
        require(root.isDirectory) { "Guest Rootfs directory is missing: $root" }

        val mounted = ArrayList<String>(mounts.size)
        val skipped = ArrayList<SkippedMount>()
        val seen = HashSet<Pair<String, String>>()

        mounts.forEach { mount ->
            val guestPath = mount.guestPath
            require(
                guestPath.startsWith("/") &&
                    guestPath != "/" &&
                    '\u0000' !in guestPath &&
                    guestPath.split('/').none { it == ".." }
            ) { "Unsafe guest mount destination: $guestPath" }

            val source = mount.source.toPath().toAbsolutePath().normalize().toFile()
            val sourcePath = source.path
            val unavailableReason = when {
                !source.exists() -> "source does not exist"
                !source.canRead() -> "source is not readable by the Android app UID"
                !source.isDirectory && !source.isFile -> "source is neither a regular file nor a directory"
                else -> null
            }
            if (unavailableReason != null) {
                if (mount.required) {
                    throw IllegalArgumentException(
                        "Required host mount source is unavailable: $sourcePath ($unavailableReason)",
                    )
                }
                skipped += SkippedMount(sourcePath, guestPath, unavailableReason)
                return@forEach
            }

            val duplicateKey = sourcePath to guestPath
            if (!seen.add(duplicateKey)) return@forEach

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
                if (target.exists() && !target.isDirectory) {
                    throw IllegalArgumentException("Guest mount target is not a directory: $guestPath")
                }
                if (!target.exists() && !target.mkdirs() && !target.isDirectory) {
                    throw IllegalStateException("Unable to create guest mount directory: $target")
                }
            } else {
                if (target.exists() && !target.isFile) {
                    throw IllegalArgumentException("Guest mount target is not a regular file: $guestPath")
                }
                if (!target.exists() && !target.createNewFile()) {
                    throw IllegalStateException("Unable to create guest mount file: $target")
                }
            }

            arguments.addAll(listOf("-b", "$sourcePath:$guestPath"))
            mounted += guestPath
        }

        return AppendReport(
            mountedGuestPaths = mounted,
            skippedMounts = skipped,
        )
    }
}
