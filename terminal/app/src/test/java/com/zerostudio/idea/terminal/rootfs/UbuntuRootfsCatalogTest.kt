package com.zerostudio.idea.terminal.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UbuntuRootfsCatalogTest {
    @Test
    fun resolvesArm64UbuntuBaseArtifact() {
        val artifact = UbuntuRootfsCatalog.resolve("24.04", "arm64-v8a")

        assertNotNull(artifact)
        assertEquals("arm64", artifact!!.architecture.ubuntuArchiveAbi)
        assertEquals("ubuntu-base-24.04.5-base-arm64.tar.gz", artifact.archiveFileName)
        assertEquals("ubuntu-24.04-arm64.tar.gz", artifact.localArchiveFileName)
        assertEquals("ubuntu-24.04-arm64", artifact.rootfsId)
        assertTrue(artifact.checksumUrl.endsWith("/24.04/release/SHA256SUMS"))
    }

    @Test
    fun resolvesX8664ToAmd64Consistently() {
        val artifact = UbuntuRootfsCatalog.resolve("26.04", "x86_64")

        assertNotNull(artifact)
        assertEquals("amd64", artifact!!.architecture.ubuntuArchiveAbi)
        assertEquals("ubuntu-26.04-amd64", artifact.rootfsId)
        assertTrue(artifact.downloadUrl.endsWith("ubuntu-base-26.04.1-base-amd64.tar.gz"))
    }

    @Test
    fun selectsFirstSupportedAbiInDevicePreferenceOrder() {
        val artifact = UbuntuRootfsCatalog.resolve(
            version = "25.10",
            supportedAndroidAbis = arrayOf("x86", "arm64-v8a", "armeabi-v7a"),
        )

        assertNotNull(artifact)
        assertEquals(RootfsArchitecture.ARM64, artifact!!.architecture)
    }

    @Test
    fun rejectsUnsupportedAndroidAbi() {
        assertNull(UbuntuRootfsCatalog.resolve("24.04", "x86"))
        assertNull(UbuntuRootfsCatalog.resolve("24.04", "riscv64"))
    }

    @Test
    fun rejectsUnknownUbuntuRelease() {
        assertNull(UbuntuRootfsCatalog.resolve("24.10", "arm64-v8a"))
    }
}
