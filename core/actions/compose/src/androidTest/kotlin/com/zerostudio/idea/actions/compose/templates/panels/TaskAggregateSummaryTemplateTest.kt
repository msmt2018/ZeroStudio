package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateStyle
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate
import com.zerostudio.idea.actions.core.task.ActionTaskSnapshot
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import java.time.Instant
import org.junit.Rule
import org.junit.Test

class TaskAggregateSummaryTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun canonicalTemplateForwardsPresentationAndAggregateWithoutOwningTaskState() {
        val aggregate = ActionTaskAggregate.from(
            listOf(
                snapshot("running", ActionTaskStatus.RUNNING, 0.25f),
                snapshot("complete", ActionTaskStatus.SUCCEEDED, 1f),
            ),
        )

        composeRule.setContent {
            MaterialTheme {
                TaskAggregateSummaryTemplate(
                    aggregate = aggregate,
                    title = "Build batch",
                    style = ActionTaskAggregateStyle.COMPACT,
                    progressStyle = ActionProgressStyle.CIRCULAR,
                )
            }
        }

        composeRule.onNodeWithText("Build batch").assertIsDisplayed()
        composeRule.onNodeWithText("Overall progress · 63%").assertIsDisplayed()
        composeRule.onNodeWithText("1 Running · 1 Completed").assertIsDisplayed()
    }

    private fun snapshot(
        id: String,
        status: ActionTaskStatus,
        progress: Float?,
    ) = ActionTaskSnapshot(
        taskId = ActionTaskId("task.template.$id"),
        actionId = ActionId("ide.test.template.$id"),
        providerId = ActionProviderId("ide.test.template-provider"),
        ownerId = "task-aggregate-template-test",
        status = status,
        progress = progress,
        createdAt = Instant.EPOCH,
        updatedAt = Instant.EPOCH,
    )
}
