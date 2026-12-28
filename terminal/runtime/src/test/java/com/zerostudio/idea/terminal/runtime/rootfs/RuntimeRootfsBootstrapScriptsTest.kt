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
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("apt-get install -y --no-install-recommends"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertFalse(script.contains("/system/bin/sh"))
    }

    @Test
    fun debianBootstrapUsesSignedRepositoryMetadataAndVerifiesLoader() {
        val script = DebianBootstrapper().bootstrapScript()

        assertTrue(script.contains("Signed-By: /usr/share/keyrings/debian-archive-keyring.gpg"))
        assertTrue(script.contains("apt-get update -o Acquire::Retries=3"))
        assertTrue(script.contains("ld-linux-aarch64.so.1"))
        assertTrue(script.contains("getconf GNU_LIBC_VERSION"))
        assertFalse(script.contains("/system/bin/sh"))
    }

    private fun assertEqualsSet(expected: Set<String>, actual: Set<String>) {
        assertTrue("Expected $expected but was $actual", expected == actual)
    }
}
