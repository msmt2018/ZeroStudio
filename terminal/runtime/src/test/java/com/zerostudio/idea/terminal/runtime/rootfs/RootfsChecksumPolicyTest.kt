package com.zerostudio.idea.terminal.runtime.rootfs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class RootfsChecksumPolicyTest {
    @Test
    fun skipsVerificationWhenBothOptionalManifestAndCatalogDigestAreAbsent() {
        val decision = RootfsChecksumPolicy.resolve(
            expectedSha256 = null,
            manifestSha256 = null,
        )

        assertNull(decision.digest)
        assertEquals(RootfsChecksumState.SKIPPED_MISSING, decision.state)
    }

    @Test
    fun verifiesUsingDownloadedManifestWhenPresent() {
        val digest = "a".repeat(64)
        val decision = RootfsChecksumPolicy.resolve(
            expectedSha256 = null,
            manifestSha256 = digest,
        )

        assertEquals(digest, decision.digest)
        assertEquals(RootfsChecksumState.VERIFIED, decision.state)
    }

    @Test
    fun retainsCatalogDigestWhenOptionalManifestIsMissing() {
        val digest = "b".repeat(64)
        val decision = RootfsChecksumPolicy.resolve(
            expectedSha256 = digest,
            manifestSha256 = null,
        )

        assertEquals(digest, decision.digest)
        assertEquals(RootfsChecksumState.VERIFIED_FROM_CATALOG, decision.state)
    }

    @Test
    fun rejectsConflictingCatalogAndManifestDigests() {
        assertThrows(java.io.IOException::class.java) {
            RootfsChecksumPolicy.resolve(
                expectedSha256 = "c".repeat(64),
                manifestSha256 = "d".repeat(64),
            )
        }
    }
}
