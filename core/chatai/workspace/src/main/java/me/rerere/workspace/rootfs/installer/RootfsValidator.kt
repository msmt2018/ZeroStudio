package me.rerere.workspace.rootfs.installer

import java.io.File

enum class ExpectedRootfsDistro { UBUNTU, DEBIAN }

data class RootfsValidationResult(
    val valid: Boolean,
    val distro: ExpectedRootfsDistro?,
    val distroId: String?,
    val codename: String?,
    val architecture: String?,
    val errors: List<String>,
)

class RootfsValidator {
    fun validate(root: File, expectedDistro: ExpectedRootfsDistro, expectedArchitecture: String): RootfsValidationResult {
        val errors = mutableListOf<String>()
        if (!root.isDirectory) errors += "Rootfs directory is missing"
        val osRelease = File(root, "etc/os-release")
        if (!osRelease.isFile) errors += "/etc/os-release is missing"
        val values = if (osRelease.isFile) parseOsRelease(osRelease.readLines()) else emptyMap()
        val id = values["ID"]?.trim('"')
        val distro = when (id) {
            "ubuntu" -> ExpectedRootfsDistro.UBUNTU
            "debian" -> ExpectedRootfsDistro.DEBIAN
            else -> null
        }
        if (distro == null) errors += "Unsupported or missing distribution ID: $id"
        else if (distro != expectedDistro) errors += "Expected $expectedDistro but found $distro"

        val shell = listOf("bin/sh", "usr/bin/sh").map { File(root, it) }.firstOrNull { it.exists() }
        if (shell == null) errors += "Guest /bin/sh is missing"
        val machine = shell?.let(::elfMachine)
        val actualArch = machine?.let(::architectureForElf)
        if (machine == null) errors += "Guest shell is not a valid ELF executable"
        else if (actualArch != expectedArchitecture) errors += "Expected $expectedArchitecture ELF, found ${actualArch ?: "unknown"}"

        val loader = when (expectedArchitecture) {
            "arm64" -> listOf("lib/ld-linux-aarch64.so.1", "usr/lib/ld-linux-aarch64.so.1")
            "armhf" -> listOf("lib/ld-linux-armhf.so.3", "lib/ld-linux.so.3")
            "amd64" -> listOf("lib64/ld-linux-x86-64.so.2", "lib/ld-linux-x86-64.so.2")
            else -> emptyList()
        }
        if (loader.isNotEmpty() && loader.none { File(root, it).exists() }) errors += "Expected glibc dynamic loader is missing"
        return RootfsValidationResult(errors.isEmpty(), distro, id, values["VERSION_CODENAME"], actualArch, errors)
    }

    private fun parseOsRelease(lines: List<String>): Map<String, String> = lines.mapNotNull { line ->
        val index = line.indexOf('=')
        if (index <= 0) null else line.substring(0, index).trim() to line.substring(index + 1).trim()
    }.toMap()

    private fun elfMachine(file: File): Int? = runCatching {
        file.inputStream().buffered().use { input ->
            val header = ByteArray(20)
            if (input.read(header) < header.size) return@runCatching null
            if (header[0] != 0x7f.toByte() || header[1] != 'E'.code.toByte() ||
                header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()) return@runCatching null
            val littleEndian = header[5].toInt() == 1
            val a = header[18].toInt() and 0xff
            val b = header[19].toInt() and 0xff
            if (littleEndian) a or (b shl 8) else (a shl 8) or b
        }
    }.getOrNull()

    private fun architectureForElf(machine: Int): String? = when (machine) {
        183 -> "arm64"
        40 -> "armhf"
        62 -> "amd64"
        3 -> "i386"
        243 -> "riscv64"
        258 -> "loong64"
        21 -> "ppc64el"
        20 -> "powerpc"\n        22 -> "s390x"
        else -> null
    }
}
