package com.zerostudio.ai.agent.planner

import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunRequest

enum class AgentEvaluationDecision {
    CONTINUE,
    COMPLETE,
    REPLAN,
    FAIL,
}

data class AgentEvaluationEvidence(
    val evidenceId: String,
    val description: String,
    val verified: Boolean,
    val source: String,
) {
    init {
        require(evidenceId.isNotBlank())
        require(description.isNotBlank())
        require(source.isNotBlank())
    }
}

data class AgentEvaluationContext(
    val currentPlan: List<AgentPlanStep>,
    val completedStepIds: Set<String>,
    val evidence: List<AgentEvaluationEvidence>,
    val previousEvaluationCount: Int = 0,
) {
    init {
        require(previousEvaluationCount >= 0)
    }
}

data class AgentEvaluation(
    val decision: AgentEvaluationDecision,
    val confidence: Double,
    val summary: String,
    val rationale: String,
    val referencedEvidenceIds: Set<String> = emptySet(),
) {
    init {
        require(confidence.isFinite() && confidence in 0.0..1.0)
        require(summary.isNotBlank())
        require(rationale.isNotBlank())
    }
}

/** Evaluation is advisory; runtime budgets, permissions and verification policy stay authoritative. */
fun interface AgentEvaluator {
    suspend fun evaluate(request: AgentRunRequest, context: AgentEvaluationContext): AgentEvaluation
}

class ValidatingAgentEvaluator(private val delegate: AgentEvaluator) : AgentEvaluator {
    override suspend fun evaluate(
        request: AgentRunRequest,
        context: AgentEvaluationContext,
    ): AgentEvaluation {
        val evaluation = delegate.evaluate(request, context)
        val evidenceById = context.evidence.associateBy { it.evidenceId }
        require(evidenceById.size == context.evidence.size) {
            "Evaluation context contains duplicate evidence IDs"
        }
        require(evaluation.referencedEvidenceIds.all(evidenceById::containsKey)) {
            "Evaluator referenced evidence that was not supplied"
        }
        if (evaluation.decision == AgentEvaluationDecision.COMPLETE) {
            require(context.currentPlan.isNotEmpty()) {
                "Completion requires a non-empty plan"
            }
            require(context.evidence.isNotEmpty()) {
                "Completion requires at least one verification evidence item"
            }
            require(context.evidence.any { it.verified }) {
                "Completion requires verified evidence"
            }
            require(context.currentPlan.all { it.id.value in context.completedStepIds }) {
                "Completion cannot be reported while plan steps remain incomplete"
            }
        }
        return evaluation
    }
}

class ConservativeAgentEvaluator : AgentEvaluator {
    override suspend fun evaluate(
        request: AgentRunRequest,
        context: AgentEvaluationContext,
    ): AgentEvaluation {
        val allStepsCompleted = context.currentPlan.isNotEmpty() &&
            context.currentPlan.all { it.id.value in context.completedStepIds }
        val verifiedEvidence = context.evidence.any { it.verified }
        return if (allStepsCompleted && verifiedEvidence) {
            AgentEvaluation(
                decision = AgentEvaluationDecision.COMPLETE,
                confidence = 1.0,
                summary = "The current plan is complete and has verified evidence.",
                rationale = "All plan steps are complete and at least one supplied evidence item is verified.",
                referencedEvidenceIds = context.evidence.filter { it.verified }.map { it.evidenceId }.toSet(),
            )
        } else {
            AgentEvaluation(
                decision = AgentEvaluationDecision.CONTINUE,
                confidence = 0.0,
                summary = "The goal is not yet verified.",
                rationale = "Continue gathering evidence or completing the remaining plan steps.",
            )
        }
    }
}
