package com.zerostudio.ai.agent.planner

import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentStepId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AgentPlanningTest {
    private val request = AgentRunRequest(
        goal = "Implement a feature",
        workspaceId = "workspace",
        agentId = AgentId("engineering"),
        modelId = "model",
        providerId = "provider",
        permissionProfileId = "read-only",
        maxSteps = 4,
    )

    @Test
    fun validatesAcyclicBoundedPlans() = runBlocking {
        val planner = ValidatingAgentPlanner(
            AgentPlanner { _, _ ->
                AgentPlanProposal(
                    steps = listOf(step("inspect"), step("implement", listOf("inspect"))),
                    rationale = "Inspect before implementing",
                    plannerId = "test",
                    plannerVersion = "1",
                )
            },
        )
        assertEquals(2, planner.createPlan(request, AgentPlanningContext(null, emptyList())).steps.size)
    }

    @Test
    fun rejectsDuplicateStepIds() {
        val planner = planner(step("same"), step("same"))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { planner.createPlan(request, AgentPlanningContext(null, emptyList())) }
        }
    }

    @Test
    fun rejectsUnknownDependencies() {
        val planner = planner(step("first", listOf("missing")))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { planner.createPlan(request, AgentPlanningContext(null, emptyList())) }
        }
    }

    @Test
    fun rejectsForwardDependenciesThatWouldExecuteOutOfOrder() {
        val planner = planner(
            step("first", listOf("second")),
            step("second"),
        )
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { planner.createPlan(request, AgentPlanningContext(null, emptyList())) }
        }
    }

    @Test
    fun rejectsDependencyCycles() {
        val planner = planner(step("first", listOf("second")), step("second", listOf("first")))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { planner.createPlan(request, AgentPlanningContext(null, emptyList())) }
        }
    }

    @Test
    fun rejectsPlansBeyondRunStepBudget() {
        val planner = planner(step("one"), step("two"), step("three"), step("four"), step("five"))
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { planner.createPlan(request, AgentPlanningContext(null, emptyList())) }
        }
    }

    private fun planner(vararg steps: AgentPlanStep): AgentPlanner =
        ValidatingAgentPlanner(
            AgentPlanner { _, _ ->
                AgentPlanProposal(steps.toList(), "test plan", "test", "1")
            },
        )

    private fun step(id: String, dependsOn: List<String> = emptyList()) = AgentPlanStep(
        id = AgentStepId(id),
        title = id,
        description = "Execute $id",
        dependsOn = dependsOn.map(::AgentStepId),
    )
}
