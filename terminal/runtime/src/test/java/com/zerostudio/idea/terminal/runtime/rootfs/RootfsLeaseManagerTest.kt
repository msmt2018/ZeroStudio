package com.zerostudio.idea.terminal.runtime.rootfs

import java.nio.file.Files
import org.junit.Assert.assertThrows
import org.junit.Test

class RootfsLeaseManagerTest {
    @Test
    fun multipleLocalSessionsShareOneRootfsLease() {
        val manager = manager()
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
        manager.acquireExclusive("ubuntu-noble-arm64").use { }
    }

    @Test
    fun leaseCloseIsIdempotent() {
        val manager = manager()
        val lease = manager.acquireShared("debian-bookworm-arm64")

        lease.close()
        lease.close()

        manager.acquireExclusive("debian-bookworm-arm64").use { }
    }

    @Test
    fun sharedLeaseCannotBeAcquiredWhileLocalWriterOwnsRootfs() {
        val manager = manager()
        val writer = manager.acquireExclusive("ubuntu-noble-arm64")

        assertThrows(IllegalStateException::class.java) {
            manager.acquireShared("ubuntu-noble-arm64")
        }

        writer.close()
        manager.acquireShared("ubuntu-noble-arm64").use { }
    }

    @Test
    fun rejectsUnsafeRootfsIdentifiers() {
        val manager = manager()

        assertThrows(IllegalArgumentException::class.java) {
            manager.acquireShared("../outside")
        }
    }

    private fun manager(): RootfsLeaseManager {
        return RootfsLeaseManager(Files.createTempDirectory("rootfs-leases").toFile())
    }
}
