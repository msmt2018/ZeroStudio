package com.zerostudio.idea.terminal.runtime.rootfs

import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RootfsLeaseManagerTest {
    @Test
    fun multipleLocalSessionsShareOneRootfsLease() {
        val directory = Files.createTempDirectory("rootfs-leases").toFile()
        val manager = RootfsLeaseManager(directory)

        val first = manager.acquireShared("ubuntu-noble-arm64")
        val second = manager.acquireShared("ubuntu-noble-arm64")

        assertThrows(IllegalStateException::class.java) {
            manager.acquireExclusive("ubuntu-noble-arm64")
        }

        first.close()
        assertThrows(IllegalStateException::class.java) {
            manager.acquireExclusive("ubuntu-noble-arm64")
        }

        second.close()
        manager.acquireExclusive("ubuntu-noble-arm64").use {
            assertTrue(it !== null)
        }
    }

    @Test
    fun leaseCloseIsIdempotent() {
        val directory = Files.createTempDirectory("rootfs-leases").toFile()
        val manager = RootfsLeaseManager(directory)
        val lease = manager.acquireShared("debian-bookworm-arm64")

        lease.close()
        lease.close()

        manager.acquireExclusive("debian-bookworm-arm64").use {
            assertTrue(it !== null)
        }
    }

    @Test
    fun rejectsUnsafeRootfsIdentifiers() {
        val directory = Files.createTempDirectory("rootfs-leases").toFile()
        val manager = RootfsLeaseManager(directory)

        assertThrows(IllegalArgumentException::class.java) {
            manager.acquireShared("../outside")
        }
    }
}
