package com.zerostudio.idea.terminal.rootfs

import java.io.File

/**
 * Writes an immutable, shell-safe Environment snapshot for one Linux session.
 *
 * Android-host-only HOME/TMPDIR/LD_LIBRARY_PATH/PATH values are intentionally
 * not copied into the guest. The guest keeps its own filesystem and loader
 * semantics while receiving IDE toolchain paths from core/common Environment.
 */
object RootfsEnvironmentSnapshot {
    private val variableName = Regex("[A-Za-z_][A-Za-z0-9_]*")

    fun write(destination: File, environment: Map<String, String>) {
        val parent = destination.parentFile
            ?: throw IllegalArgumentException("Environment snapshot requires a parent directory")
        check(parent.isDirectory || parent.mkdirs()) {
            "Unable to create environment snapshot directory: ${parent.absolutePath}"
        }
        destination.writeText(render(environment))
    }

    fun render(environment: Map<String, String>): String = buildString {
        environment.forEach { (name, value) ->
            if (!variableName.matches(name)) return@forEach
            if (name in HOST_ONLY_VARIABLES) return@forEach
            append("export ").append(name).append("='")
                .append(value.replace("'", "'\"'\"'"))
                .appendLine("'")
        }

        appendLine("export HOME=\"\${TERMIX_ROOTFS_HOME:-/root}\"")
        appendLine("export TMPDIR=/tmp")
        appendLine("unset LD_LIBRARY_PATH")
        appendLine("PATH=\"\${PATH:-/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin}:\${ANDROIDIDE_TOOLCHAIN_PATH:-}\"")
        appendLine("export PATH")
    }

    private val HOST_ONLY_VARIABLES = setOf(
        "HOME",
        "TMPDIR",
        "LD_LIBRARY_PATH",
        "PATH",
        "LINKER",
        "NATIVE_LIB_DIR",
        "PKG_PATH",
        "PROOT_LOADER",
        "PROOT_LOADER_32",
        "PROOT_TMP_DIR",
        "PROROOT_TMP_DIR",
        "PROROOT_RUNTIME_DIR",
    )
}
