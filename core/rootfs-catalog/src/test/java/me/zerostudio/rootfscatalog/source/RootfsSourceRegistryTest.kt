package me.zerostudio.rootfscatalog.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class RootfsSourceRegistryTest {
    @Test fun resolvesAllFourLogicalSources() {
        val registry = RootfsSourceRegistry()
        assertEquals(4, registry.all().size)
        assertEquals("debian-lxc-default", registry.find(
            URI("https://images.linuxcontainers.org/images/debian/trixie/arm64/default/build/rootfs.tar.xz")
        )?.id)
        assertEquals("debian-lxc-cloud", registry.find(
            URI("https://images.linuxcontainers.org/images/debian/trixie/arm64/cloud/build/rootfs.tar.xz")
        )?.id)
    }

    @Test fun ignoresHttpsUrisWithoutAHost() {
        val registry = RootfsSourceRegistry()
        assertEquals(null, registry.find(URI("https:/images/debian/trixie/arm64/default/rootfs.tar.xz")))
    }

    @Test fun rejectsNonHttpsSources() {
        val rejected = runCatching {
            RootfsSource("unsafe", "Unsafe", RootfsDistribution.DEBIAN,
                RootfsSourceProfile.LXC_DEFAULT, URI("http://example.org/rootfs"),
                setOf("arm64"), setOf("tar.xz"))
        }.isFailure
        assertTrue(rejected)
    }
}
