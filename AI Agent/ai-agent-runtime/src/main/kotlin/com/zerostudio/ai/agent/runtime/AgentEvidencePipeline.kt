package com.zerostudio.ai.agent.runtime

import com.zerostudio.ai.agent.planner.AgentEvaluationEvidence

enum class AgentEvidenceTrust {
    UNTRUSTED,
    VERIFIED,
    REJECTED,
}

data class AgentEvidenceCandidate(
    val evidenceId: String,
    val description: String,
    val sourceId: String,
    val sourceRevision: String?,
    val observedAtEpochMillis: Long,
    val payloadSha256: String,
) {
    init {
        require(evidenceId.isNotBlank())
        require(description.isNotBlank())
        require(sourceId.isNotBlank())
        require(sourceRevision == null || sourceRevision.isNotBlank())
        require(observedAtEpochMillis > 0)
        require(payloadSha256.matches(Regex("[a-f0-9]{64}")))
    }
}

data class AgentEvidenceVerificationRequest(
    val candidate: AgentEvidenceCandidate,
    val nowEpochMillis: Long,
)

data class AgentEvidenceVerification(
    val accepted: Boolean,
    val verifierId: String,
    val verifierVersion: String,
    val verifiedSourceRevision: String?,
    val reason: String,
) {
    init {
        require(verifierId.isNotBlank())
        require(verifierVersion.isNotBlank())
        require(reason.isNotBlank())
        require(verifiedSourceRevision == null || verifiedSourceRevision.isNotBlank())
    }
}

fun interface AgentEvidenceVerifier {
    suspend fun verify(request: AgentEvidenceVerificationRequest): AgentEvidenceVerification
}

data class AgentEvidencePipelineResult(
    val accepted: List<AgentEvaluationEvidence>,
    val rejectedEvidenceIds: List<String>,
)

class AgentEvidencePipeline(
    private val verifier: AgentEvidenceVerifier,
    private val maxAgeMillis: Long = 5 * 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    init {
        require(maxAgeMillis > 0)
    }

    suspend fun verify(candidates: List<AgentEvidenceCandidate>): AgentEvidencePipelineResult {
        require(candidates.map { it.evidenceId }.distinct().size == candidates.size) {
            "Evidence candidate IDs must be unique"
        }
        val now = clock()
        require(now > 0)
        val accepted = mutableListOf<AgentEvaluationEvidence>()
        val rejected = mutableListOf<String>()
        for (candidate in candidates) {
            val age = now - candidate.observedAtEpochMillis
            if (age < 0 || age > maxAgeMillis) {
                rejected += candidate.evidenceId
                continue
            }
            val result = verifier.verify(AgentEvidenceVerificationRequest(candidate, now))
            val freshRevision = candidate.sourceRevision != null &&
                result.verifiedSourceRevision == candidate.sourceRevision
            if (!result.accepted || !freshRevision) {
                rejected += candidate.evidenceId
                continue
            }
            accepted += AgentEvaluationEvidence(
                evidenceId = candidate.evidenceId,
                description = candidate.description,
                verified = true,
                source = "${candidate.sourceId}:${result.verifierId}@${result.verifierVersion}",
            )
        }
        return AgentEvidencePipelineResult(accepted, rejected)
    }
}
