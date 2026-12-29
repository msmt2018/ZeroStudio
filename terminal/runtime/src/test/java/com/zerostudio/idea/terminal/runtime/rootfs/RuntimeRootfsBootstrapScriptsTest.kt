package com.zerostudio.idea.terminal.runtime.rootfs

import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.DebianBootstrapper
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.RuntimeRootfsBootstrapperRegistry
import com.zerostudio.idea.terminal.runtime.rootfs.bootstrap.UbuntuBootstrapper
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeRootfsBootstrapScriptsTest {
    @Test
    fun registryResolvesOnlySupportedLinuxDistributions() {
        val registry = RuntimeRootfsBootstrapperRegistry()

        assertNotNull(registry.resolve(mapOf("ID" to "ubuntu")))
        assertNotNull(registry.resolve(mapOf("ID" to "debian")))
        assertNull(registry.resolve(mapOf("ID" to "alpine")))
        assertEqualsSet(setOf("ubuntu", "debian"), registry.supportedDistributionIds())
    }

    @Test
    fun ubuntuBootstrapPreparesAptAndVerifiesGuestGlibc() {
        val script = UbuntuBootstrapper().bootstrapScript()

        assertTrue(script.contains("ports.ubuntu.com/ubuntu-ports"))
        assertTrue(script.contains("old-releases.ubuntu.com/ubuntu"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("apt-get install -y --no-install-recommends"))
        assertTrue(script.contains("bash-completion"))
        assertTrue(script.contains("iproute2"))
        assertFalse(script.contains("build-essential"))
        assertFalse(script.contains("cmake"))
        assertFalse(script.contains("ninja-build"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains("mkdir -p /root /run /var/run /var/lock"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
        assertTrue(script.contains("locale-gen en_US.UTF-8"))
        assertTrue(script.contains("LANG=C.UTF-8"))
        assertTrue(script.contains("ldconfig -p >/dev/null"))
        assertTrue(script.contains("command -v python3"))
        assertTrue(script.contains("apt-get clean"))
        assertTrue(script.contains(".zerostudio-runtime-bootstrap-ready"))
        assertFalse(script.contains("/system/bin/sh"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndVerifiesLoader() {
        val script = DebianBootstrapper().bootstrapScript()

        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("bash-completion"))
        assertTrue(script.contains("iproute2"))
        assertFalse(script.contains("build-essential"))
        assertFalse(script.contains("clang"))
        assertFalse(script.contains("cmake"))
        assertTrue(script.contains("ld-linux-aarch64.so.1"))
        assertTrue(script.contains("mkdir -p /root /run /var/run /var/lock"))
        assertTrue(script.contains("chmod 1777 /tmp /var/tmp"))
        assertTrue(script.contains("locale-gen en_US.UTF-8"))
        assertTrue(script.contains("LANG=C.UTF-8"))
        assertTrue(script.contains("ldconfig -p >/dev/null"))
        assertTrue(script.contains("command -v python3"))
        assertTrue(script.contains("apt-get clean"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertTrue(script.contains(".zerostudio-runtime-bootstrap-ready"))
        assertFalse(script.contains("/system/bin/sh"))
    }

    @Test
    fun debianBootstrapSupportsI386MultiarchRootfs() {
        val script = DebianBootstrapper().bootstrapScript()

        assertTrue(script.contains("arm64|armhf|amd64|i386"))
        assertTrue(script.contains("i386) test -e /lib/ld-linux.so.2"))
    }

    private fun assertEqualsSet(expected: Set<String>, actual: Set<String>) {
        assertTrue("Expected $expected but was $actual", expected == actual)
    }
}
