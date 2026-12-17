package me.rerere.workspace.rootfs.runtime

import java.io.File
import me.rerere.workspace.rootfs.installer.RootfsCommandRunner

data class RootfsRuntimeCheck(
    val prootAvailable: Boolean,
    val guestShellAvailable: Boolean,
    val guestArchitecture: String?,
    val glibcVersion: String?,
    val errors: List<String>,
) {
    val valid: Boolean get() = errors.isEmpty()
}

class RootfsRuntimeValidator(private val runner: RootfsCommandRunner) {
    fun validate(rootfs: File, proot: File, expectedArchitecture: String): RootfsRuntimeCheck {
        val errors = mutableListOf<String>()
        val prootAvailable = proot.isFile && proot.canExecute()
        if (!prootAvailable) errors += "PRoot executable is missing or not executable"

        val shell = listOf(File(rootfs, "bin/sh"), File(rootfs, "usr/bin/sh"))
            .firstOrNull { it.isFile && it.canExecute() }
        if (shell == null) errors += "Guest shell is missing or not executable"

        var architecture: String? = null
        var glibc: String? = null
        if (prootAvailable && shell != null) {
            val script = """
                set -eu
                test -x /bin/sh
                command -v dpkg >/dev/null
                command -v getconf >/dev/null
                printf 'ARCH='
                dpkg --print-architecture
                printf 'GLIBC='
                getconf GNU_LIBC_VERSION
                case "${'$'}(dpkg --print-architecture)" in
                    arm64) test -e /lib/ld-linux-aarch64.so.1 || test -e /lib/aarch64-linux-gnu/ld-linux-aarch64.so.1 ;;
                    armhf) test -e /lib/ld-linux-armhf.so.3 || test -e /lib/arm-linux-gnueabihf/ld-linux-armhf.so.3 ;;
                    amd64) test -e /lib64/ld-linux-x86-64.so.2 || test -e /lib/x86_64-linux-gnu/ld-linux-x86-64.so.2 ;;
                    i386) test -e /lib/ld-linux.so.2 || test -e /lib/i386-linux-gnu/ld-linux.so.2 ;;
                    *) echo 'Unsupported guest architecture' >&2; exit 31 ;;
                esac
                command -v ldconfig >/dev/null
                ldconfig -p >/dev/null
            """.trimIndent()
            val result = runner.run(
                listOf(
                    proot.absolutePath, "--kill-on-exit", "-0", "--link2symlink",
                    "-r", rootfs.absolutePath, "/bin/sh", "-c", script,
                ),
                rootfs,
                30_000,
            )
            if (result.successful) {
                val lines = result.stdout.lineSequence().map(String::trim).toList()
                architecture = lines.firstOrNull { it.startsWith("ARCH=") }
                    ?.substringAfter("ARCH=")?.takeIf(String::isNotBlank)
                glibc = lines.firstOrNull { it.startsWith("GLIBC=") }
                    ?.substringAfter("GLIBC=")?.takeIf { it.startsWith("glibc ") }
                if (architecture == null) errors += "Guest dpkg architecture could not be detected"
                else if (architecture != expectedArchitecture) {
                    errors += "Guest architecture mismatch: expected $expectedArchitecture, detected $architecture"
                }
                if (glibc == null) errors += "Guest glibc could not be verified"
            } else {
                errors += "Guest runtime probe failed: ${'$'}{result.stderr.ifBlank { result.stdout }.take(4096)}"
            }
        }

        return RootfsRuntimeCheck(prootAvailable, shell != null, architecture, glibc, errors)
    }
}
