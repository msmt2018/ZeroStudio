package com.zerostudio.ai.agent.planner

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentStepId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentEvaluationTest {
    private val request = AgentRunRequest(
        goal = "Build the project",
        workspaceId = "workspace",
        agentId = AgentId("engineering"),
        modelId = "model",
        providerId = "provider",
        permissionProfileId = "read-only",
    )

    @Test
    fun conservativeEvaluatorDoesNotCompleteWithoutVerifiedEvidence() = runBlocking {
        val result = ConservativeAgentEvaluator().evaluate(
            request,
            AgentEvaluationContext(
                currentPlan = listOf(step("build")),
                completedStepIds = setOf("build"),
                evidence = listOf(AgentEvaluationEvidence("log", "Build command requested", false, "tool")),
            ),
        )
        assertEquals(AgentEvaluationDecision.CONTINUE, result.decision)
    }

    @Test
    fun conservativeEvaluatorCompletesOnlyAfterVerifiedPlanEvidence() = runBlocking {
        val result = ConservativeAgentEvaluator().evaluate(
            request,
            AgentEvaluationContext(
                currentPlan = listOf(step("build")),
                completedStepIds = setOf("build"),
                evidence = listOf(AgentEvaluationEvidence("test", "Unit tests passed", true, "test-runner")),
            ),
        )
        assertEquals(AgentEvaluationDecision.COMPLETE, result.decision)
    }

    @Test
    fun validatingEvaluatorRejectsCompletionWithoutVerifiedEvidence() {
        val evaluator = ValidatingAgentEvaluator(
            AgentEvaluator { _, _ ->
                AgentEvaluation(
                    AgentEvaluationDecision.COMPLETE,
                    0.99,
                    "Done",
                    "The model said it is done.",
                )
            },
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                evaluator.evaluate(
                    request,
                    AgentEvaluationContext(
                        currentPlan = listOf(step("build")),
                        completedStepIds = setOf("build"),
                        evidence = listOf(AgentEvaluationEvidence("log", "No verified result", false, "tool")),
                    ),
                )
            }
        }
    }

    @Test
    fun validatingEvaluatorRejectsUnknownEvidenceReferences() {
        val evaluator = ValidatingAgentEvaluator(
            AgentEvaluator { _, _ ->
                AgentEvaluation(
                    AgentEvaluationDecision.CONTINUE,
                    0.5,
                    "Continue",
                    "Need more work.",
                    referencedEvidenceIds = setOf("missing"),
                )
            },
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                evaluator.evaluate(request, AgentEvaluationContext(emptyList(), emptySet(), emptyList()))
            }
        }
    }

    private fun step(id: String) = AgentPlanStep(
        id = AgentStepId(id),
        title = id,
        description = "Run $id",
    )
}
