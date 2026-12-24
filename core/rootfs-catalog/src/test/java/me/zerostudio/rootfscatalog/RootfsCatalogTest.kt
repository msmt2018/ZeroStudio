package me.zerostudio.rootfscatalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.junit.Test

@RunWith(RobolectricTestRunner::class)
class RootfsCatalogTest {
    @Test
    fun mapsAndroidAbisToLinuxArchiveArchitectures() {
        assertEquals("arm64", RootfsCatalog.archiveArchitecture("arm64-v8a"))
        assertEquals("armhf", RootfsCatalog.archiveArchitecture("armeabi-v7a"))
        assertEquals("amd64", RootfsCatalog.archiveArchitecture("x86_64"))
        assertEquals(null, RootfsCatalog.archiveArchitecture("x86"))
    }

    @Test
    fun groupsAllBuildsBySourceReleaseProfileAndArchitecture() {
        val entries = listOf(
            entry("ubuntu-base-minimal", "noble", "minimal", "arm64", "20261215"),
            entry("ubuntu-base-minimal", "noble", "minimal", "arm64", "20261216"),
            entry("ubuntu-base-minimal", "jammy", "minimal", "arm64", "20261216"),
            entry("ubuntu-base-minimal", "noble", "minimal", "amd64", "20261216"),
        )
        val versions = RootfsCatalog.versions(entries, RootfsCatalog.UBUNTU_BASE_MINIMAL, arrayOf("arm64-v8a"))
        assertEquals(3, versions.size)
        val nobleArm64 = versions.first { it.release == "noble" && it.architecture == "arm64" }
        assertEquals(2, nobleArm64.builds.size)
        assertEquals("20261216", nobleArm64.latest.build)
        assertTrue(versions.first().architecture == "arm64")
    }

    @Test
    fun recommendsUbuntu2404MinimalForArm64() {
        val stable = entry(
            RootfsCatalog.UBUNTU_BASE_MINIMAL, "noble", "minimal", "arm64", "release",
            "https://cdimage.ubuntu.com/ubuntu-base/releases/noble/release/ubuntu-base-24.04.5-base-arm64.tar.gz",
        )
        val daily = entry(
            RootfsCatalog.UBUNTU_BASE_MINIMAL, "noble", "minimal", "arm64", "daily/current",
            "https://cdimage.ubuntu.com/ubuntu-base/noble/daily/current/noble-base-arm64.tar.gz",
        )
        val recommended = RootfsCatalog.recommended(
            listOf(stable, daily), RootfsCatalog.UBUNTU_BASE_MINIMAL, arrayOf("arm64-v8a"),
        )
        assertNotNull(recommended)
        assertEquals(stable.url, recommended!!.url)
    }

    @Test
    fun exposesEveryDebianReleaseAndKeepsBookwormAsRecommended() {
        val entries = listOf(
            entry(RootfsCatalog.DEBIAN_LXC_DEFAULT, "bookworm", "default", "arm64", "20261213"),
            entry(RootfsCatalog.DEBIAN_LXC_DEFAULT, "trixie", "default", "arm64", "20261216"),
            entry(RootfsCatalog.DEBIAN_LXC_DEFAULT, "forky", "default", "arm64", "20261216"),
            entry(RootfsCatalog.DEBIAN_LXC_CLOUD, "bookworm", "cloud", "arm64", "20261213"),
            entry(RootfsCatalog.DEBIAN_LXC_CLOUD, "trixie", "cloud", "arm64", "20261216"),
        )

        val defaultVersions = RootfsCatalog.versions(
            entries, RootfsCatalog.DEBIAN_LXC_DEFAULT, arrayOf("arm64-v8a"),
        )
        val cloudVersions = RootfsCatalog.versions(
            entries, RootfsCatalog.DEBIAN_LXC_CLOUD, arrayOf("arm64-v8a"),
        )

        assertEquals(setOf("bookworm", "trixie", "forky"), defaultVersions.map { it.release }.toSet())
        assertEquals(setOf("bookworm", "trixie"), cloudVersions.map { it.release }.toSet())
        assertTrue(defaultVersions.single { it.release == "bookworm" }.recommended)
        assertTrue(cloudVersions.single { it.release == "bookworm" }.recommended)
        assertTrue(defaultVersions.filter { it.release != "bookworm" }.none { it.recommended })
        assertTrue(cloudVersions.filter { it.release != "bookworm" }.none { it.recommended })
    }

    @Test
    fun recommendsDebianBookwormInsteadOfNewerUnreleasedPresets() {
        val bookworm = entry(
            RootfsCatalog.DEBIAN_LXC_DEFAULT, "bookworm", "default", "arm64", "20261213",
            "https://images.linuxcontainers.org/images/debian/bookworm/arm64/default/20261213/rootfs.tar.xz",
        )
        val trixie = entry(
            RootfsCatalog.DEBIAN_LXC_DEFAULT, "trixie", "default", "arm64", "20261216",
            "https://images.linuxcontainers.org/images/debian/trixie/arm64/default/20261216/rootfs.tar.xz",
        )

        val recommended = RootfsCatalog.recommended(
            listOf(bookworm, trixie), RootfsCatalog.DEBIAN_LXC_DEFAULT, arrayOf("arm64-v8a"),
        )

        assertEquals(bookworm.url, recommended?.url)
    }

    @Test
    fun neverRecommendsAnIncompatibleArchitecture() {
        val amd64 = entry("ubuntu-base-minimal", "noble", "minimal", "amd64", "release")
        assertEquals(
            null,
            RootfsCatalog.recommended(listOf(amd64), RootfsCatalog.UBUNTU_BASE_MINIMAL, arrayOf("arm64-v8a")),
        )
    }

    @Test
    fun bundledArchiveIndexContainsAllInstallableRootfsUrls() {
        val entries = RootfsCatalog.load(RuntimeEnvironment.getApplication())
        assertEquals(1626, entries.size)
        assertEquals(1482, entries.count { it.sourceId == RootfsCatalog.UBUNTU_BASE_MINIMAL })
        assertEquals(72, entries.count { it.sourceId == RootfsCatalog.UBUNTU_WSL_STANDARD })
        assertEquals(39, entries.count { it.sourceId == RootfsCatalog.DEBIAN_LXC_DEFAULT })
        assertEquals(33, entries.count { it.sourceId == RootfsCatalog.DEBIAN_LXC_CLOUD })
        assertTrue(entries.any { it.release == "noble" && it.profile == "minimal" && it.architecture == "arm64" })
    }

    @Test
    fun bundledResourceIndexRetainsEverySourceUrl() {
        val urls = RootfsCatalog.loadAllSourceUrls(RuntimeEnvironment.getApplication())
        assertEquals(5445, urls.size)
        assertTrue(urls.any { it.endsWith("/SHA256SUMS") })
        assertTrue(urls.any { it.endsWith(".gpg") })
        assertTrue(urls.any { it.endsWith(".zsync") })
    }


    private fun entry(
        source: String,
        release: String,
        profile: String,
        arch: String,
        build: String,
        url: String = "https://example.org/$release/$arch/$build/rootfs.tar.gz",
    ) = RootfsCatalogEntry(
        url = url, name = url.substringAfterLast('/'), sourceId = source,
        distribution = if (source.startsWith("debian")) "debian" else "ubuntu",
        release = release, releaseLabel = release, profile = profile,
        architecture = arch, build = build, format = "tar.gz",
        lastModified = build, size = "1M",
    )
}
