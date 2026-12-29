package com.zerostudio.ai.agent.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentEvidencePipelineTest {
    private fun candidate(id: String = "build", revision: String? = "r1", observedAt: Long = 1_000L) =
        AgentEvidenceCandidate(id, "Build completed", "ci/build", revision, observedAt, "a".repeat(64))

    @Test
    fun acceptsOnlyVerifierApprovedEvidenceWithMatchingRevision() = runBlocking {
        val pipeline = AgentEvidencePipeline(
            verifier = AgentEvidenceVerifier { request ->
                AgentEvidenceVerification(true, "ci-verifier", "2", request.candidate.sourceRevision, "Build result matched expected commit")
            },
            maxAgeMillis = 500,
            clock = { 1_100L },
        )
        val result = pipeline.verify(listOf(candidate()))
        assertEquals(listOf("build"), result.accepted.map { it.evidenceId })
        assertTrue(result.accepted.single().verified)
        assertTrue(result.rejectedEvidenceIds.isEmpty())
    }

    @Test
    fun rejectsStaleOrRevisionMismatchedEvidence() = runBlocking {
        val pipeline = AgentEvidencePipeline(
            verifier = AgentEvidenceVerifier {
                AgentEvidenceVerification(true, "ci-verifier", "2", "different-revision", "Revision mismatch")
            },
            maxAgeMillis = 50,
            clock = { 1_100L },
        )
        val result = pipeline.verify(listOf(candidate("stale", observedAt = 900L), candidate("mismatch", observedAt = 1_090L)))
        assertTrue(result.accepted.isEmpty())
        assertEquals(setOf("stale", "mismatch"), result.rejectedEvidenceIds.toSet())
    }

    @Test
    fun verifierRejectionFailsClosed() = runBlocking {
        val pipeline = AgentEvidencePipeline(
            verifier = AgentEvidenceVerifier {
                AgentEvidenceVerification(false, "verifier", "1", it.candidate.sourceRevision, "Could not verify")
            },
            clock = { 1_100L },
        )
        val result = pipeline.verify(listOf(candidate()))
        assertTrue(result.accepted.isEmpty())
        assertEquals(listOf("build"), result.rejectedEvidenceIds)
    }

    @Test(expected = IllegalArgumentException::class)
    fun duplicateEvidenceIdsAreRejected() = runBlocking {
        AgentEvidencePipeline(
            verifier = AgentEvidenceVerifier {
                AgentEvidenceVerification(false, "verifier", "1", it.candidate.sourceRevision, "Rejected")
            },
            clock = { 1_100L },
        ).verify(listOf(candidate(), candidate()))
        Unit
    }
}
