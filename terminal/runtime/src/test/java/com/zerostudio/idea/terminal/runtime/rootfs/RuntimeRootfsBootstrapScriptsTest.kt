package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.AlpineBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.ArchBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.DebianBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.GenericPosixBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.RuntimeRootfsBootstrapperRegistry
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.UbuntuBootstrapper
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsBootstrapScriptsTest {
    @Test
    fun registryResolvesSupportedDistributionsAndOptionalGenericFallback() {
        val strict = RuntimeRootfsBootstrapperRegistry(allowGenericFallback = false)
        assertTrue(strict.resolve(mapOf("ID" to "ubuntu")) is UbuntuBootstrapper)
        assertTrue(strict.resolve(mapOf("ID" to "debian")) is DebianBootstrapper)
        assertTrue(strict.resolve(mapOf("ID" to "alpine")) is AlpineBootstrapper)
        assertTrue(strict.resolve(mapOf("ID" to "archarm")) is ArchBootstrapper)
        assertNull(strict.resolve(mapOf("ID" to "nixos")))
        assertEquals(setOf("ubuntu", "debian", "alpine", "arch"), strict.supportedDistributionIds())

        val permissive = RuntimeRootfsBootstrapperRegistry(allowGenericFallback = true)
        assertTrue(permissive.resolve(mapOf("ID" to "nixos")) is GenericPosixBootstrapper)
    }

    @Test
    fun allBootstrapScriptsHaveValidPosixShellSyntaxAndWriteReadyMarker() {
        val scripts = listOf(
            "ubuntu" to UbuntuBootstrapper().bootstrapScript(),
            "debian" to DebianBootstrapper().bootstrapScript(),
            "alpine" to AlpineBootstrapper().bootstrapScript(),
            "arch" to ArchBootstrapper().bootstrapScript(),
            "generic" to GenericPosixBootstrapper().bootstrapScript(),
        )
        scripts.forEach { (name, script) ->
            assertTrue("$name bootstrap must write ready marker", script.contains(".zerostudio-runtime-bootstrap-ready"))
            assertFalse("$name bootstrap must not invoke Android host shell", script.contains("/system/bin/sh"))
            assertShellSyntax(name, script)
        }
    }

    @Test
    fun ubuntuAndDebianBootstrapPreserveShellVariableExpansion() {
        val ubuntu = UbuntuBootstrapper().bootstrapScript()
        assertTrue(
            ubuntu.contains(
                "suite=${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}CODENAME architecture=${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}ARCH mirror=${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}MIRROR",
            ),
        )
        assertTrue(
            ubuntu.contains(
                "Ubuntu suite ${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}CODENAME (${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}ARCH)",
            ),
        )

        val debian = DebianBootstrapper().bootstrapScript()
        assertTrue(
            debian.contains(
                "suite=${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}CODENAME architecture=${'
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}}ARCH",
            ),
        )
    }

    @Test
    fun ubuntuBootstrapPreparesAptAndVerifiesGuestGlibc() {
        val script = UbuntuBootstrapper().bootstrapScript()
        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertFalse("Active and development releases must not be redirected to old-releases", script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("Existing APT sources were preserved"))
        assertTrue(script.contains("dpkg configuration is incomplete"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndSupportsI386() {
        val script = DebianBootstrapper().bootstrapScript()
        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
        assertNotNull(RuntimeRootfsBootstrapperRegistry().resolve(mapOf("ID" to "debian")))
    }

    private fun assertShellSyntax(name: String, script: String) {
        val file = Files.createTempFile("bootstrap-$name-", ".sh").toFile()
        try {
            file.writeText(script, Charsets.UTF_8)
            val process = ProcessBuilder("/bin/sh", "-n", file.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            assertTrue("$name bootstrap has invalid POSIX shell syntax:\n$output", process.waitFor() == 0)
        } finally {
            file.delete()
        }
    }
}