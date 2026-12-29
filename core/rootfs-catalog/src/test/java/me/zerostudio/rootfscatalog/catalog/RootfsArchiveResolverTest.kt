package me.zerostudio.rootfscatalog.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RootfsArchiveResolverTest {
    private val arm64 = arrayOf("arm64-v8a")

    @Test
    fun resolvesUbuntuBaseMinimalReleaseArchive() {
        val result = RootfsArchiveResolver.resolve(
            "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04-base-arm64.tar.gz",
            arm64,
        )

        assertNotNull(result)
        assertEquals("ubuntu", result?.distribution)
        assertEquals("noble", result?.release)
        assertEquals("minimal", result?.profile)
        assertEquals("arm64", result?.architecture)
        assertEquals("tar.gz", result?.format)
        assertEquals("ubuntu-base-24.04-base-arm64.tar.gz", result?.archiveFileName)
    }

    @Test
    fun resolvesUbuntuWslStandardArchive() {
        val result = RootfsArchiveResolver.resolve(
            "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
            arm64,
        )

        assertNotNull(result)
        assertEquals("ubuntu", result?.distribution)
        assertEquals("noble", result?.release)
        assertEquals("standard", result?.profile)
    }

    @Test
    fun resolvesDebianLxcDefaultArchive() {
        val result = RootfsArchiveResolver.resolve(
            "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261213_05%3A24/rootfs.tar.xz",
            arm64,
        )

        assertNotNull(result)
        assertEquals("debian", result?.distribution)
        assertEquals("bookworm", result?.release)
        assertEquals("default", result?.profile)
        assertEquals("arm64", result?.architecture)
        assertEquals("tar.xz", result?.format)
    }

    @Test
    fun rejectsArchiveForDifferentGuestArchitecture() {
        assertNull(
            RootfsArchiveResolver.resolve(
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04-base-amd64.tar.gz",
                arm64,
            ),
        )
    }

    @Test
    fun rejectsUntrustedHostsAndNonArchiveFiles() {
        assertNull(
            RootfsArchiveResolver.resolve(
                "https://example.invalid/ubuntu-base-24.04-base-arm64.tar.gz",
                arm64,
            ),
        )
        assertNull(
            RootfsArchiveResolver.resolve(
                "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/SHA256SUMS",
                arm64,
            ),
        )
    }

    @Test
    fun stableRootfsIdentityIsDerivedFromTheCanonicalArchiveUrl() {
        val url = "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04-base-arm64.tar.gz"
        val first = RootfsArchiveResolver.resolve(url, arm64)
        val second = RootfsArchiveResolver.resolve(url, arm64)

        assertNotNull(first)
        assertEquals(first?.rootfsId, second?.rootfsId)
        assertEquals(first?.checksumUrl, second?.checksumUrl)
    }
    @Test
    fun resolvesSha256ForExactArchiveName() {
        val digest = "0123456789abcdef".repeat(4)
        val manifest = """
            $digest  unrelated.tar.gz
            $digest *nested/ubuntu-rootfs.tar.gz
        """.trimIndent()

        assertEquals(
            digest,
            RootfsArchiveResolver.resolveSha256(manifest, "ubuntu-rootfs.tar.gz"),
        )
    }

    @Test
    fun doesNotReuseDigestFromDifferentArchive() {
        val digest = "abcdef0123456789".repeat(4)
        val manifest = "$digest  another-rootfs.tar.gz"

        assertNull(RootfsArchiveResolver.resolveSha256(manifest, "ubuntu-rootfs.tar.gz"))
    }

    @Test
    fun rejectsMalformedDigestAndEmptyArchiveName() {
        val manifest = "not-a-sha256  ubuntu-rootfs.tar.gz"

        assertNull(RootfsArchiveResolver.resolveSha256(manifest, "ubuntu-rootfs.tar.gz"))
        assertNull(RootfsArchiveResolver.resolveSha256("".padEnd(64, 'a'), ""))
    }

}
