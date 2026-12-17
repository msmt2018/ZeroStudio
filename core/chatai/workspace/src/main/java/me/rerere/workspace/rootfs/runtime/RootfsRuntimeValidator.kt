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
    val valid get() = errors.isEmpty()
}

class RootfsRuntimeValidator(private val runner: RootfsCommandRunner) {
    fun validate(rootfs: File, proot: File, expectedArchitecture: String): RootfsRuntimeCheck {
        val errors = mutableListOf<String>()
        val prootAvailable = proot.isFile && proot.canExecute()
        if (!prootAvailable) errors += "PRoot executable is missing or not executable"
        val shell = listOf(File(rootfs, "bin/sh"), File(rootfs, "usr/bin/sh")).firstOrNull { it.canExecute() }
        if (shell == null) errors += "Guest shell is missing"
        var architecture: String? = null
        var glibc: String? = null
        if (prootAvailable && shell != null) {
            val result = runner.run(listOf(proot.absolutePath, "-0", "-r", rootfs.absolutePath,
                "/usr/bin/getconf", "GNU_LIBC_VERSION"), rootfs, 30_000)
            if (result.successful) {
                glibc = result.stdout.trim().takeIf { it.startsWith("glibc ") }
                if (glibc == null) errors += "Guest glibc could not be verified"
            } else errors += "Guest runtime probe failed: ${result.stderr}"
            architecture = expectedArchitecture.takeIf { it in setOf("arm64", "armhf", "amd64", "i386", "riscv64", "loong64") }
            if (architecture == null) errors += "Unsupported expected architecture"
        }
        return RootfsRuntimeCheck(prootAvailable, shell != null, architecture, glibc, errors)
    }
}
