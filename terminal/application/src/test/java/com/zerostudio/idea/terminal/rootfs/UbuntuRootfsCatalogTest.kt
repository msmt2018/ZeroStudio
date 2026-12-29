package com.zerostudio.idea.terminal.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UbuntuRootfsCatalogTest {
    @Test
    fun resolvesArm64UbuntuStandardWslArtifact() {
        val artifact = UbuntuRootfsCatalog.resolve("24.04", "arm64-v8a")

        assertNotNull(artifact)
        assertEquals("arm64", artifact!!.architecture.ubuntuArchiveAbi)
        assertEquals("ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz", artifact.archiveFileName)
        assertEquals("ubuntu-24.04-standard-arm64.tar.gz", artifact.localArchiveFileName)
        assertEquals("ubuntu-24.04-standard-arm64", artifact.rootfsId)
        assertTrue(artifact.checksumUrl.endsWith("/wsl/releases/noble/current/SHA256SUMS"))
    }

    @Test
    fun resolvesX8664ToAmd64Consistently() {
        val artifact = UbuntuRootfsCatalog.resolve("26.04", "x86_64")

        assertNotNull(artifact)
        assertEquals("amd64", artifact!!.architecture.ubuntuArchiveAbi)
        assertEquals("ubuntu-26.04-minimal-amd64", artifact.rootfsId)
        assertTrue(artifact.downloadUrl.endsWith("ubuntu-base-26.04.1-base-amd64.tar.gz"))
    }

    @Test
    fun resolvesUbuntuBaseMinimalWhenExplicitlySelected() {
        val artifact = UbuntuRootfsCatalog.resolve("24.04-minimal", "arm64-v8a")

        assertNotNull(artifact)
        assertEquals("ubuntu-base-24.04.5-base-arm64.tar.gz", artifact!!.archiveFileName)
        assertEquals("ubuntu-24.04-minimal-arm64", artifact.rootfsId)
        assertTrue(artifact.checksumUrl.endsWith("/noble/release/SHA256SUMS"))
    }

    @Test
    fun resolvesCustomHttpsRootfsArchive() {
        val artifact = UbuntuRootfsCatalog.resolveCustom(
            "https://example.org/rootfs/arm64/custom.tar.gz",
            "arm64-v8a",
        )

        assertNotNull(artifact)
        assertEquals("custom.tar.gz", artifact!!.archiveFileName)
        assertTrue(artifact.checksumRequired)
        assertEquals("https://example.org/rootfs/arm64/custom.tar.gz", artifact.downloadUrl)
    }

    @Test
    fun resolvesDebianLxcDefaultRootfs() {
        val artifact = UbuntuRootfsCatalog.resolve("Debian 12 Bookworm", "arm64-v8a")

        assertNotNull(artifact)
        assertEquals("rootfs.tar.xz", artifact!!.archiveFileName)
        assertEquals("debian-12-bookworm-default-arm64.tar.xz", artifact.localArchiveFileName)
        assertEquals("debian-12-bookworm-default-arm64", artifact.rootfsId)
        assertEquals("debian", artifact.distribution)
        assertTrue(artifact.isDebian)
        assertTrue(artifact.downloadUrl.contains("/images/debian/bookworm/arm64/default/"))
        assertTrue(artifact.checksumUrl.endsWith("/SHA256SUMS"))
    }

    @Test
    fun detectsDebianDistributionFromCatalogArchiveUrls() {
        val artifact = UbuntuRootfsCatalog.resolve(
            "https://images.linuxcontainers.org/images/debian/bookworm/arm64/cloud/20261213_05%3A24/rootfs.tar.xz",
            "arm64-v8a",
        )

        assertNotNull(artifact)
        assertEquals("debian", artifact!!.distribution)
        assertTrue(artifact.isDebian)
        assertEquals("debian-lxc-cloud", UbuntuRootfsCatalog.sourceId(artifact.downloadUrl))
    }

    @Test
    fun customDebianArchiveIsMarkedAsDebian() {
        val artifact = UbuntuRootfsCatalog.resolveCustom(
            "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261216_05%3A24/rootfs.tar.xz",
            "arm64-v8a",
        )

        assertNotNull(artifact)
        assertEquals("debian", artifact!!.distribution)
        assertTrue(artifact.isDebian)
    }
    @Test
    fun rejectsNonArchiveCustomUrl() {
        assertNull(UbuntuRootfsCatalog.resolveCustom("https://example.org/", "arm64-v8a"))
        assertNull(UbuntuRootfsCatalog.resolveCustom("http://example.org/rootfs.tar.gz", "arm64-v8a"))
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

    @Test
    fun doesNotExposeUnreleasedDebianPresets() {
        assertNull(UbuntuRootfsCatalog.resolve("Debian 13 Trixie", "arm64-v8a"))
        assertNull(UbuntuRootfsCatalog.resolve("Debian 14 Forky", "arm64-v8a"))
    }

    @Test
    fun groupsVersionsBySelectedDownloadSource() {
        assertTrue(UbuntuRootfsCatalog.versions("ubuntu-wsl-standard").contains("24.04"))
        assertTrue(UbuntuRootfsCatalog.versions("ubuntu-base-minimal").contains("24.04-minimal"))
        assertTrue(UbuntuRootfsCatalog.versions("debian-lxc-default").contains("Debian 12 Bookworm"))
        assertTrue(UbuntuRootfsCatalog.versions("debian-lxc-cloud").contains("Debian 12 Bookworm Cloud"))
    }

    @Test
    fun marksUbuntu2404MinimalAndDebianStableAsRecommended() {
        assertTrue(UbuntuRootfsCatalog.isRecommended("24.04-minimal"))
        assertTrue(UbuntuRootfsCatalog.isRecommended("Debian 12 Bookworm"))
    }


    @Test
    fun resolvesDateStampedCatalogUrlsWithChecksumVerification() {
        val base = UbuntuRootfsCatalog.resolve(
            "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
            "arm64-v8a",
        )
        assertNotNull(base)
        assertEquals("ubuntu-base-24.04.5-base-arm64.tar.gz", base!!.archiveFileName)
        assertTrue(base.checksumRequired)
        assertTrue(base.checksumUrl.endsWith("/SHA256SUMS"))

        val wsl = UbuntuRootfsCatalog.resolve(
            "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
            "arm64-v8a",
        )
        assertNotNull(wsl)
        assertEquals("ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz", wsl!!.archiveFileName)

        val debian = UbuntuRootfsCatalog.resolve(
            "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261213_05%3A24/rootfs.tar.xz",
            "arm64-v8a",
        )
        assertNotNull(debian)
        assertEquals("rootfs.tar.xz", debian!!.archiveFileName)
        assertTrue(debian.checksumRequired)
    }

    @Test
    fun rejectsCatalogUrlWhenArchiveArchitectureDoesNotMatchDevice() {
        assertNull(
            UbuntuRootfsCatalog.resolve(
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
                "x86_64",
            ),
        )
    }

}
