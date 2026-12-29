package com.zerostudio.ai.agent.ui

import com.zerostudio.ai.agent.api.AgentEvent
import com.zerostudio.ai.agent.api.AgentEventEnvelope
import com.zerostudio.ai.agent.api.AgentId
import com.zerostudio.ai.agent.api.AgentInvocationId
import com.zerostudio.ai.agent.api.AgentPlanStep
import com.zerostudio.ai.agent.api.AgentRunId
import com.zerostudio.ai.agent.api.AgentRunSnapshot
import com.zerostudio.ai.agent.api.AgentRunStatus
import com.zerostudio.ai.agent.api.AgentStepId
import com.zerostudio.ai.agent.api.AgentStepStatus
import com.zerostudio.ai.agent.api.AgentToolId
import com.zerostudio.ai.agent.api.AgentToolResult
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentWorkbenchEventReducerTest {

    @Test
    fun assistantDeltasAreAppendedToOneStableMessage() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val first = AgentWorkbenchEventReducer.reduce(initial, envelope(1, AgentEvent.AssistantDelta("Hello")))
        val second = AgentWorkbenchEventReducer.reduce(first, envelope(2, AgentEvent.AssistantDelta(" world")))

        val assistant = second.messages.single() as AgentWorkbenchMessage.Assistant
        assertEquals("Hello world", assistant.text)
        assertEquals(2L, second.lastEventSequence)
    }

    @Test
    fun planAndStepEventsUpdateTheMatchingStep() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val planned = AgentWorkbenchEventReducer.reduce(
            initial,
            envelope(1, AgentEvent.PlanUpdated(listOf(step()))),
        )
        val running = AgentWorkbenchEventReducer.reduce(
            planned,
            envelope(2, AgentEvent.StepStatusChanged(AgentStepId("step-1"), AgentStepStatus.RUNNING)),
        )

        assertEquals(AgentStepStatus.RUNNING, running.plan.single().status)
    }

    @Test
    fun approvalAndToolEventsTrackInvocationLifecycle() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val requested = AgentWorkbenchEventReducer.reduce(
            initial,
            envelope(
                1,
                AgentEvent.ToolCallRequested(
                    AgentInvocationId("invoke-1"),
                    AgentToolId("workspace.read"),
                    JsonObject(emptyMap()),
                ),
            ),
        )
        val approval = AgentWorkbenchEventReducer.reduce(
            requested,
            envelope(
                2,
                AgentEvent.ApprovalRequested(
                    approvalId = "approval-1",
                    invocationId = AgentInvocationId("invoke-1"),
                    toolId = AgentToolId("workspace.read"),
                    summary = "Read project file",
                    expiresAtEpochMillis = 99_999,
                ),
            ),
        )
        val started = AgentWorkbenchEventReducer.reduce(
            approval,
            envelope(
                3,
                AgentEvent.ToolCallStarted(
                    AgentInvocationId("invoke-1"),
                    AgentToolId("workspace.read"),
                ),
            ),
        )
        val completed = AgentWorkbenchEventReducer.reduce(
            started,
            envelope(
                4,
                AgentEvent.ToolCallCompleted(
                    AgentInvocationId("invoke-1"),
                    AgentToolResult(isError = false, content = "file contents"),
                ),
            ),
        )

        assertEquals(1, approval.pendingApprovals.size)
        assertTrue(started.pendingApprovals.isEmpty())
        assertEquals(AgentWorkbenchToolPhase.SUCCEEDED, completed.toolActivities.single().phase)
        assertEquals("file contents", completed.toolActivities.single().outputSummary)
    }

    @Test
    fun duplicateEventsAreIgnored() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val event = envelope(1, AgentEvent.AssistantDelta("once"))
        val first = AgentWorkbenchEventReducer.reduce(initial, event)
        val duplicate = AgentWorkbenchEventReducer.reduce(first, event)

        assertSame(first, duplicate)
        assertEquals("once", (duplicate.messages.single() as AgentWorkbenchMessage.Assistant).text)
    }

    @Test
    fun sequenceGapFailsClosedUntilSnapshotReload() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 4))
        val gap = AgentWorkbenchEventReducer.reduce(
            initial,
            envelope(6, AgentEvent.AssistantDelta("must not be projected")),
        )

        assertTrue(gap.hasSequenceGap)
        assertFalse(gap.canSend)
        assertTrue(gap.messages.isEmpty())
        assertEquals(4L, gap.lastEventSequence)
    }

    @Test
    fun terminalStatusDoesNotFinishProjectionBeforeRunSummary() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val status = AgentWorkbenchEventReducer.reduce(
            initial,
            envelope(
                1,
                AgentEvent.RunStatusChanged(
                    previous = AgentRunStatus.EXECUTING,
                    current = AgentRunStatus.SUCCEEDED,
                ),
            ),
        )
        val finished = AgentWorkbenchEventReducer.reduce(
            status,
            envelope(2, AgentEvent.RunFinished(AgentRunStatus.SUCCEEDED, "Completed successfully")),
        )

        assertTrue(status.isSending)
        assertFalse(finished.isSending)
        assertEquals("Completed successfully", (finished.messages.single() as AgentWorkbenchMessage.Assistant).text)
    }

    @Test
    fun snapshotReconnectReplaysFromSequenceOneAndPreservesUserPrompts() {
        val runSnapshot = snapshot(sequence = 8)
        val current = AgentWorkbenchUiState(
            activeRunId = runSnapshot.runId,
            lastEventSequence = 8,
            hasSequenceGap = true,
            messages = listOf(
                AgentWorkbenchMessage.User(id = "user-1", text = "Inspect this project"),
                AgentWorkbenchMessage.Assistant(id = "assistant-run-1", text = "partial output"),
                AgentWorkbenchMessage.Assistant(id = "warning-run-1-4", text = "old warning"),
            ),
        )

        val replay = AgentWorkbenchEventReducer.replayFromSnapshot(runSnapshot, current)
        val firstEvent = AgentWorkbenchEventReducer.reduce(
            replay,
            envelope(1, AgentEvent.AssistantDelta("replayed output")),
        )

        assertEquals(0L, replay.lastEventSequence)
        assertFalse(replay.hasSequenceGap)
        assertEquals(listOf("user-1"), replay.messages.map { it.id })
        assertEquals(1L, firstEvent.lastEventSequence)
        assertEquals(
            "replayed output",
            (firstEvent.messages.last() as AgentWorkbenchMessage.Assistant).text,
        )
    }

    @Test
    fun eventsFromAnotherRunAreIgnored() {
        val initial = AgentWorkbenchEventReducer.fromSnapshot(snapshot(sequence = 0))
        val foreign = AgentEventEnvelope(
            runId = AgentRunId("other-run"),
            sequence = 1,
            occurredAtEpochMillis = 1,
            event = AgentEvent.AssistantDelta("foreign"),
        )

        assertSame(initial, AgentWorkbenchEventReducer.reduce(initial, foreign))
    }

    private fun snapshot(sequence: Long) = AgentRunSnapshot(
        runId = AgentRunId("run-1"),
        agentId = AgentId("agent-1"),
        workspaceId = "workspace-1",
        status = AgentRunStatus.EXECUTING,
        createdAtEpochMillis = 1,
        updatedAtEpochMillis = 1,
        sequence = sequence,
    )

    private fun envelope(sequence: Long, event: AgentEvent) = AgentEventEnvelope(
        runId = AgentRunId("run-1"),
        sequence = sequence,
        occurredAtEpochMillis = sequence,
        event = event,
    )

    private fun step() = AgentPlanStep(
        id = AgentStepId("step-1"),
        title = "Inspect source",
        description = "Read project source",
    )
}
