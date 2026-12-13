package com.zerostudio.idea.actions.core.task

import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class ActionTaskAggregateTest {

    @Test
    fun computesWeightedProgressAcrossQueuedRunningAndTerminalTasks() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                task("queued", ActionTaskStatus.QUEUED),
                task("running", ActionTaskStatus.RUNNING, progress = 0.5f),
                task("success", ActionTaskStatus.SUCCEEDED, progress = 1f),
                task("failed", ActionTaskStatus.FAILED),
            ),
        )

        assertEquals(4, aggregate.totalCount)
        assertEquals(1, aggregate.queuedCount)
        assertEquals(1, aggregate.runningCount)
        assertEquals(1, aggregate.succeededCount)
        assertEquals(1, aggregate.failedCount)
        assertEquals(0.625f, aggregate.progress!!, 0.0001f)
        assertEquals(62, aggregate.completionPercent)
        assertEquals(2, aggregate.activeCount)
        assertFalse(aggregate.isTerminal)
        assertTrue(aggregate.hasFailures)
    }

    @Test
    fun activeTaskWithoutProgressMakesAggregateIndeterminate() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                task("running", ActionTaskStatus.RUNNING),
                task("queued", ActionTaskStatus.QUEUED),
                task("success", ActionTaskStatus.SUCCEEDED),
            ),
        )

        assertNull(aggregate.progress)
        assertNull(aggregate.completionPercent)
        assertEquals(1, aggregate.terminalCount)
    }

    @Test
    fun allTerminalTasksProduceCompleteWorkProgressWithoutHidingFailures() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                task("success", ActionTaskStatus.SUCCEEDED),
                task("partial", ActionTaskStatus.PARTIALLY_SUCCEEDED),
                task("failed", ActionTaskStatus.FAILED),
                task("cancelled", ActionTaskStatus.CANCELLED),
            ),
        )

        assertEquals(1f, aggregate.progress!!, 0f)
        assertEquals(100, aggregate.completionPercent)
        assertTrue(aggregate.isTerminal)
        assertTrue(aggregate.hasFailures)
        assertTrue(aggregate.hasPartialSuccess)
    }

    @Test
    fun emptyAggregateIsExplicitAndDoesNotPretendToHaveProgress() {
        assertEquals(ActionTaskAggregate.EMPTY, ActionTaskAggregate.from(emptyList()))
        assertNull(ActionTaskAggregate.EMPTY.progress)
        assertFalse(ActionTaskAggregate.EMPTY.isTerminal)
    }

    @Test
    fun duplicateTaskIdsAreRejectedRatherThanDoubleCounted() {
        val duplicate = task("same", ActionTaskStatus.QUEUED)
        assertThrows(IllegalArgumentException::class.java) {
            ActionTaskAggregate.from(listOf(duplicate, duplicate))
        }
    }

    private fun task(
        id: String,
        status: ActionTaskStatus,
        progress: Float? = null,
    ) = ActionTaskSnapshot(
        taskId = ActionTaskId("task.$id"),
        actionId = ActionId("ide.test.$id"),
        providerId = ActionProviderId("ide.test.provider"),
        ownerId = "aggregate-test-owner",
        status = status,
        progress = progress,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )
}
