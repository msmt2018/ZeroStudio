package me.rerere.workspace

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RootfsSourceCatalogTest {
    @Test
    fun defaultsToOfficialUbuntuWslStandardRootfs() {
        val source = RootfsSourceCatalog.default

        assertEquals(RootfsSourceCatalog.DEFAULT_SOURCE_ID, source.id)
        assertEquals(
            "https://cloud-images.ubuntu.com/wsl/releases/noble/current/ubuntu-noble-wsl-arm64-24.04lts.rootfs.tar.gz",
            source.url,
        )
        assertFalse(source.id.contains("minimal"))
    }

    @Test
    fun exposesUbuntuMinimalAndDebianDefaultSources() {
        assertNotNull(RootfsSourceCatalog.find("ubuntu-24.04-base-arm64"))
        assertNotNull(RootfsSourceCatalog.find("ubuntu-22.04-base-arm64"))
        assertNotNull(RootfsSourceCatalog.find("debian-13-trixie-default-arm64"))
        assertNotNull(RootfsSourceCatalog.find("debian-12-bookworm-default-arm64"))
    }

    @Test
    fun acceptsDirectHttpsRootfsArchives() {
        assertEquals(
            "https://example.org/rootfs/rootfs.tar.xz",
            RootfsSourceCatalog.validateArchiveUrl(" https://example.org/rootfs/rootfs.tar.xz "),
        )
        assertEquals(
            "https://example.org/rootfs/ubuntu.wsl",
            RootfsSourceCatalog.validateArchiveUrl("https://example.org/rootfs/ubuntu.wsl"),
        )
    }

    @Test
    fun rejectsNonArchiveAndInsecureUrls() {
        assertThrows(IllegalArgumentException::class.java) {
            RootfsSourceCatalog.validateArchiveUrl("https://example.org/")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootfsSourceCatalog.validateArchiveUrl("https://example.org/disk.qcow2")
        }
        assertThrows(IllegalArgumentException::class.java) {
            RootfsSourceCatalog.validateArchiveUrl("http://example.org/rootfs.tar.gz")
        }
    }
}
