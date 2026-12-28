package com.zerostudio.ai.agent.planner

import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunRequest
import com.zerostudio.ai.agent.api.AgentStepId

data class AgentPlanningContext(
    val contextSnapshotId: String?,
    val observations: List<AgentPlanningObservation>,
    val previousPlan: List<AgentPlanStep> = emptyList(),
    val completedStepIds: Set<String> = emptySet(),
)

data class AgentPlanningObservation(
    val sourceId: String,
    val content: String,
    val trustLabel: String,
    val revision: String? = null,
) {
    init {
        require(sourceId.isNotBlank())
        require(trustLabel.isNotBlank())
    }
}

data class AgentPlanProposal(
    val steps: List<AgentPlanStep>,
    val rationale: String,
    val plannerId: String,
    val plannerVersion: String,
) {
    init {
        require(rationale.isNotBlank())
        require(plannerId.isNotBlank())
        require(plannerVersion.isNotBlank())
    }
}

/** Produces an advisory plan. A proposal never grants tool permissions. */
fun interface AgentPlanner {
    suspend fun createPlan(request: AgentRunRequest, context: AgentPlanningContext): AgentPlanProposal
}

class ValidatingAgentPlanner(private val delegate: AgentPlanner) : AgentPlanner {
    override suspend fun createPlan(
        request: AgentRunRequest,
        context: AgentPlanningContext,
    ): AgentPlanProposal {
        val proposal = delegate.createPlan(request, context)
        validate(proposal, request.maxSteps)
        return proposal
    }

    companion object {
        fun validate(proposal: AgentPlanProposal, maxSteps: Int) {
            require(maxSteps > 0) { "maxSteps must be positive" }
            val steps = proposal.steps
            require(steps.isNotEmpty()) { "A plan must contain at least one step" }
            require(steps.size <= maxSteps) {
                "Plan contains ${steps.size} steps, exceeding the run limit of $maxSteps"
            }
            val ids = steps.map { it.id.value }
            require(ids.all(String::isNotBlank)) { "Plan step IDs must not be blank" }
            require(ids.distinct().size == ids.size) { "Plan step IDs must be unique" }
            val knownIds = ids.toSet()
            val positionById = ids.withIndex().associate { it.value to it.index }

            steps.forEachIndexed { index, step ->
                require(step.title.isNotBlank()) { "Plan step titles must not be blank" }
                require(step.description.isNotBlank()) { "Plan step descriptions must not be blank" }
                require(step.dependsOn.distinct().size == step.dependsOn.size) {
                    "Plan step ${step.id.value} contains duplicate dependencies"
                }
                val unknown = step.dependsOn.map { it.value }.filterNot(knownIds::contains)
                require(unknown.isEmpty()) {
                    "Plan step ${step.id.value} depends on unknown steps: ${unknown.joinToString()}"
                }
                val forwardDependencies = step.dependsOn
                    .filter { positionById.getValue(it.value) >= index }
                require(forwardDependencies.isEmpty()) {
                    "Plan steps must be ordered after their dependencies; step ${step.id.value} has forward dependencies"
                }
            }

            val dependencies = steps.associate { step ->
                step.id.value to step.dependsOn.map { it.value }
            }
            val visiting = HashSet<String>()
            val visited = HashSet<String>()
            fun visit(id: String) {
                if (id in visited) return
                require(visiting.add(id)) { "Plan dependency graph contains a cycle at step $id" }
                dependencies.getValue(id).forEach(::visit)
                visiting.remove(id)
                visited.add(id)
            }
            ids.forEach(::visit)
        }
    }
}

/** Safe deterministic fallback; it does not claim that the goal has been completed. */
class SingleGoalAgentPlanner : AgentPlanner {
    override suspend fun createPlan(
        request: AgentRunRequest,
        context: AgentPlanningContext,
    ): AgentPlanProposal = AgentPlanProposal(
        steps = listOf(
            AgentPlanStep(
                id = AgentStepId("goal"),
                title = "Advance the requested goal",
                description = request.goal,
            ),
        ),
        rationale = "A single bounded goal step is used until a task-specific planner is configured.",
        plannerId = ID,
        plannerVersion = VERSION,
    )

    companion object {
        const val ID = "zerostudio.planner.single-goal"
        const val VERSION = "1"
    }
}
