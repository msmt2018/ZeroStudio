package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TaskQueueMenuTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun aggregateProgressAndTaskStatusAreRenderedFromHostSnapshots() {
        val tasks = listOf(
            snapshot("running", ActionTaskStatus.RUNNING, 0.5f, "Indexing source files"),
            snapshot("done", ActionTaskStatus.SUCCEEDED, 1f),
        )
        composeRule.setContent {
            MaterialTheme {
                TaskQueueMenuTemplate(
                    expanded = true,
                    onExpandedChange = {},
                    tasks = tasks,
                    taskTitle = { if (it.taskId.value == "task.running") "Index project" else "Completed project" },
                    onOpenTask = {},
                )
            }
        }

        composeRule.onNodeWithText("1 active · 2 total").assertIsDisplayed()
        composeRule.onNodeWithText("Task queue summary").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress · 75%").assertIsDisplayed()
        composeRule.onNodeWithText("Index project").assertIsDisplayed()
        composeRule.onNodeWithText("Indexing source files").assertIsDisplayed()
        composeRule.onNodeWithText("Completed project").assertIsDisplayed()
    }

    @Test
    fun runningTaskCancellationIsAnExplicitHostIntent() {
        val task = snapshot("running", ActionTaskStatus.RUNNING, null)
        var cancelled: ActionTaskId? = null
        composeRule.setContent {
            MaterialTheme {
                TaskQueueMenuTemplate(
                    expanded = true,
                    onExpandedChange = {},
                    tasks = listOf(task),
                    onCancelTask = { cancelled = it },
                )
            }
        }

        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(task.taskId, cancelled) }
    }

    @Test
    fun clearCompletedOnlyAppearsWhenTerminalTasksExistAndIsHostOwned() {
        var clearCount = 0
        composeRule.setContent {
            MaterialTheme {
                TaskQueueMenuTemplate(
                    expanded = true,
                    onExpandedChange = {},
                    tasks = listOf(snapshot("done", ActionTaskStatus.SUCCEEDED, 1f)),
                    onClearCompleted = { clearCount++ },
                )
            }
        }

        composeRule.onNodeWithText("Clear completed").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(1, clearCount) }
    }

    @Test
    fun indeterminateRunningTaskDoesNotPublishInventedAggregatePercentage() {
        composeRule.setContent {
            MaterialTheme {
                TaskQueueMenuTemplate(
                    expanded = true,
                    onExpandedChange = {},
                    tasks = listOf(snapshot("running", ActionTaskStatus.RUNNING, null)),
                )
            }
        }

        composeRule.onNodeWithText("Overall progress").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Overall progress · 0%").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun terminalFailureRemainsFailureWhenAggregateWorkReachesOneHundredPercent() {
        composeRule.setContent {
            MaterialTheme {
                TaskQueueMenuTemplate(
                    expanded = true,
                    onExpandedChange = {},
                    tasks = listOf(
                        snapshot("done", ActionTaskStatus.SUCCEEDED, 1f),
                        snapshot("failed", ActionTaskStatus.FAILED, null),
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Failed").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress · 100%").assertIsDisplayed()
    }

    private fun snapshot(
        id: String,
        status: ActionTaskStatus,
        progress: Float?,
        progressText: String? = null,
    ) = ActionTaskSnapshot(
        taskId = ActionTaskId("task.$id"),
        actionId = ActionId("ide.test.$id"),
        providerId = ActionProviderId("ide.test.provider"),
        ownerId = "task-queue-test-owner",
        status = status,
        progress = progress,
        progressText = progressText,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )
}
