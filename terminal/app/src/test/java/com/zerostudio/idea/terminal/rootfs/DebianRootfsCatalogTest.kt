package com.zerostudio.idea.terminal.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DebianRootfsCatalogTest {
    @Test
    fun resolvesArm64BookwormArtifact() {
        val artifact = requireNotNull(DebianRootfsCatalog.resolve("bookworm", "arm64-v8a"))
        assertNotNull(artifact)
        assertEquals("debian-bookworm-aarch64", artifact!!.rootfsId)
        assertEquals(
            "debian-bookworm-aarch64-pd-v4.7.0.tar.xz",
            artifact.archiveFileName,
        )
        assertEquals(
            "4baa32280cc70b67e2c650777c1d974349f0cdf23afaabc305ad3bc6182b8df8",
            artifact.sha256,
        )
    }

    @Test
    fun resolvesArmV7AndX8664Architectures() {
        assertEquals(
            DebianRootfsArchitecture.ARMHF,
            DebianRootfsCatalog.resolve("bookworm", "armeabi-v7a")?.architecture,
        )
        assertEquals(
            DebianRootfsArchitecture.AMD64,
            DebianRootfsCatalog.resolve("bookworm", "x86_64")?.architecture,
        )
    }

    @Test
    fun rejectsUnsupportedVersionAndAbi() {
        assertNull(DebianRootfsCatalog.resolve("trixie", "arm64-v8a"))
        assertNull(DebianRootfsCatalog.resolve("bookworm", "armeabi"))
    }
}
