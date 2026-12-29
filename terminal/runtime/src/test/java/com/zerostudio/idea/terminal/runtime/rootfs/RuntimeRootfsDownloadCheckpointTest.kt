package com.zerostudio.idea.terminal.runtime.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RuntimeRootfsDownloadCheckpointTest {
    @Test
    fun parsesGnuSha256SumsEntryWithBinaryMarker() {
        val digest = "a".repeat(64)
        val manifest = "$digest *ubuntu-noble-arm64.tar.gz\n"

        assertEquals(
            digest,
            RootfsChecksumManifest.parseDigest(manifest, "ubuntu-noble-arm64.tar.gz"),
        )
    }

    @Test
    fun parsesManifestPathByArchiveBasename() {
        val digest = "b".repeat(64)
        val manifest = "$digest  ./releases/ubuntu-noble-arm64.tar.gz\n"

        assertEquals(
            digest,
            RootfsChecksumManifest.parseDigest(manifest, "ubuntu-noble-arm64.tar.gz"),
        )
    }

    @Test
    fun returnsNoDigestWhenManifestDoesNotContainArchive() {
        val manifest = "${"c".repeat(64)}  another-rootfs.tar.xz\n"

        assertNull(RootfsChecksumManifest.parseDigest(manifest, "ubuntu-noble-arm64.tar.gz"))
    }
}
