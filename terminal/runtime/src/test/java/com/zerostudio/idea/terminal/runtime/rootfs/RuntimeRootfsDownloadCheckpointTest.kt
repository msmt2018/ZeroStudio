package com.zerostudio.idea.terminal.runtime.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
    @Test
    fun catalogDigestIsUsedWhenManifestIsMissing() {
        val digest = "d".repeat(64)

        val decision = RootfsChecksumPolicy.resolve(digest, null)

        assertEquals(digest, decision.digest)
        assertEquals(RootfsChecksumState.VERIFIED_FROM_CATALOG, decision.state)
    }

    @Test
    fun verificationIsSkippedOnlyWhenBothDigestSourcesAreMissing() {
        val decision = RootfsChecksumPolicy.resolve(null, null)

        assertNull(decision.digest)
        assertEquals(RootfsChecksumState.SKIPPED_MISSING, decision.state)
    }

    @Test
    fun catalogAndManifestDigestMustAgree() {
        val failure = runCatching {
            RootfsChecksumPolicy.resolve("a".repeat(64), "b".repeat(64))
        }.exceptionOrNull()

        assertTrue(failure is java.io.IOException)
    }

    @Test
    fun invalidCatalogDigestIsRejected() {
        val failure = runCatching {
            RootfsChecksumPolicy.resolve("not-a-sha256", null)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

}
