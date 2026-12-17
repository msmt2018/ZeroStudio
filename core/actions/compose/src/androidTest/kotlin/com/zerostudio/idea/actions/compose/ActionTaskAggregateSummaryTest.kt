package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateSummary
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import java.time.Instant
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionTaskAggregateSummaryTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun determinateAggregateShowsWorkPercentageAndIndependentOutcomeCounts() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                snapshot("running", ActionTaskStatus.RUNNING, 0.5f),
                snapshot("succeeded", ActionTaskStatus.SUCCEEDED, 1f),
                snapshot("failed", ActionTaskStatus.FAILED, null),
                snapshot("queued", ActionTaskStatus.QUEUED, null),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionTaskAggregateSummary(
                    aggregate = aggregate,
                    title = "Workspace tasks",
                    style = ActionTaskAggregateStyle.CARD,
                    progressStyle = ActionProgressStyle.RING,
                )
            }
        }

        composeRule.onNodeWithText("Workspace tasks").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress · 63%").assertIsDisplayed()
        composeRule.onNodeWithText("1 Queued · 1 Running · 1 Completed · 1 Failed").assertIsDisplayed()
    }

    @Test
    fun unknownRunningProgressRemainsIndeterminateAndDoesNotInventZeroPercent() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                snapshot("running", ActionTaskStatus.RUNNING, null),
                snapshot("queued", ActionTaskStatus.QUEUED, null),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionTaskAggregateSummary(
                    aggregate = aggregate,
                    style = ActionTaskAggregateStyle.BANNER,
                    progressStyle = ActionProgressStyle.DOTS,
                )
            }
        }

        composeRule.onNodeWithText("Overall progress").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Overall progress · 0%").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun hostLabelsAndPercentageVisibilityAreIndependentPresentationInputs() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                snapshot("running-localized", ActionTaskStatus.RUNNING, 0.25f),
                snapshot("queued-localized", ActionTaskStatus.QUEUED, null),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionTaskAggregateSummary(
                    aggregate = aggregate,
                    title = "Procesos",
                    queuedLabel = "En cola",
                    runningLabel = "Ejecutando",
                    succeededLabel = "Listo",
                    partialLabel = "Parcial",
                    failedLabel = "Error",
                    cancelledLabel = "Cancelado",
                    style = ActionTaskAggregateStyle.INLINE,
                    progressStyle = ActionProgressStyle.LINEAR,
                    showPercentage = false,
                )
            }
        }

        composeRule.onNodeWithText("Procesos").assertIsDisplayed()
        composeRule.onNodeWithText("1 Ejecutando · 1 En cola").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Overall progress · 13%").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun terminalFailureKeepsFailureStatusWhileWorkCompletionReachesOneHundredPercent() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                snapshot("succeeded", ActionTaskStatus.SUCCEEDED, 1f),
                snapshot("failed", ActionTaskStatus.FAILED, null),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionTaskAggregateSummary(
                    aggregate = aggregate,
                    style = ActionTaskAggregateStyle.OUTLINED_CARD,
                    feedbackColors = ActionFeedbackColors(
                        success = androidx.compose.ui.graphics.Color.Green,
                        warning = androidx.compose.ui.graphics.Color.Yellow,
                        error = androidx.compose.ui.graphics.Color.Red,
                        info = androidx.compose.ui.graphics.Color.Blue,
                        neutral = androidx.compose.ui.graphics.Color.Gray,
                    ),
                )
            }
        }

        composeRule.onNodeWithText("Failed").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress · 100%").assertIsDisplayed()
    }

    @Test
    fun emptyAggregateUsesExplicitEmptyStateWithoutProgress() {
        composeRule.setContent {
            MaterialTheme {
                ActionTaskAggregateSummary(
                    aggregate = ActionTaskAggregate.EMPTY,
                    emptyLabel = "Nothing queued",
                )
            }
        }

        composeRule.onNodeWithText("Nothing queued").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Overall progress").fetchSemanticsNodes().isEmpty())
    }

    private fun snapshot(
        id: String,
        status: ActionTaskStatus,
        progress: Float?,
    ) = ActionTaskSnapshot(
        taskId = ActionTaskId("task.aggregate.$id"),
        actionId = ActionId("ide.test.aggregate.$id"),
        providerId = ActionProviderId("ide.test.aggregate-provider"),
        ownerId = "aggregate-summary-test",
        status = status,
        progress = progress,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )
}
