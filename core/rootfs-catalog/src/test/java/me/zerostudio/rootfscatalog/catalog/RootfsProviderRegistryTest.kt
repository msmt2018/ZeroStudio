package me.zerostudio.rootfscatalog.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.URI

/** Regression coverage for source-provider routing and archive metadata. */
class RootfsProviderRegistryTest {
    private val registry = RootfsProviderRegistry()

    @Test fun parsesUbuntuBaseStableArchive() {
        val result = registry.parse(URI("https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04-base-arm64.tar.gz"))
        assertNotNull(result)
        assertEquals("ubuntu-base-minimal", result?.sourceId)
        assertEquals("noble", result?.release)
        assertEquals("arm64", result?.architecture)
    }

    @Test fun parsesUbuntuWslArchive() {
        val result = registry.parse(URI("https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-amd64.rootfs.tar.gz"))
        assertNotNull(result)
        assertEquals("ubuntu-wsl-standard", result?.sourceId)
        assertEquals("amd64", result?.architecture)
    }

    @Test fun parsesDebianDefaultAndCloudSeparately() {
        val base = "https://images.linuxcontainers.org/images/debian/trixie/arm64"
        val default = registry.parse(URI("$base/default/20261213_05:24/rootfs.tar.xz"))
        val cloud = registry.parse(URI("$base/cloud/20261213_05:24/rootfs.tar.xz"))
        assertEquals("debian-lxc-default", default?.sourceId)
        assertEquals("debian-lxc-cloud", cloud?.sourceId)
        assertEquals("trixie", default?.release)
        assertEquals("arm64", default?.architecture)
    }

    @Test fun rejectsUnknownHostAndHttp() {
        assertNull(registry.parse("https://example.com/rootfs.tar.xz"))
        assertNull(registry.parse("http://images.linuxcontainers.org/images/debian/trixie/arm64/default/build/rootfs.tar.xz"))
    }

    @Test fun rejectsCredentialedNonStandardPortAndFragmentUrls() {
        val archive = "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/build/rootfs.tar.xz"
        assertNull(registry.parse(archive.replace("https://", "https://attacker@example.com@")))
        assertNull(registry.parse(archive.replace("images.linuxcontainers.org", "images.linuxcontainers.org:8443")))
        assertNull(registry.parse("$archive#untrusted-fragment"))
    }

    @Test fun acceptsHttpsSchemeWithoutCaseSensitivity() {
        val result = registry.parse(URI("HTTPS://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04-base-arm64.tar.gz"))
        assertNotNull(result)
        assertEquals("ubuntu-base-minimal", result?.sourceId)
    }
}
