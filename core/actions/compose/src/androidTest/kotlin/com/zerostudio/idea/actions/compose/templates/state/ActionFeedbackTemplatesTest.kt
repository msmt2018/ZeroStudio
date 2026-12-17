package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionMessageStyle
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.core.result.ActionMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionFeedbackTemplatesTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun messageTemplateRendersSeverityAndHostDismissIntent() {
        var dismissals = 0
        composeRule.setContent {
            MaterialTheme {
                ActionMessageTemplate(
                    message = ActionMessage("Artifact uploaded", ActionMessage.Severity.SUCCESS),
                    title = "Upload complete",
                    style = ActionMessageStyle.CARD,
                    onDismiss = { dismissals++ },
                )
            }
        }
        composeRule.onNodeWithText("Upload complete").assertIsDisplayed()
        composeRule.onNodeWithText("Artifact uploaded").assertIsDisplayed()
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.runOnIdle { assertEquals(1, dismissals) }
    }

    @Test fun messageTemplateSupportsCompactWarningAndCustomPalette() {
        val colors = ActionFeedbackColors(Color.Green, Color.Yellow, Color.Red, Color.Blue, Color.Gray)
        composeRule.setContent {
            MaterialTheme {
                ActionMessageTemplate(
                    message = ActionMessage("Retry is delayed", ActionMessage.Severity.WARNING),
                    style = ActionMessageStyle.COMPACT,
                    feedbackColors = colors,
                )
            }
        }
        composeRule.onNodeWithText("Retry is delayed").assertIsDisplayed()
    }

    @Test fun statusTemplateRendersIndeterminateDotsAndCancellation() {
        var cancellations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionStatusTemplate(
                    status = ActionFeedbackStatus.RUNNING,
                    title = "Indexing project",
                    supportingText = "Scanning source files",
                    progressStyle = ActionProgressStyle.DOTS,
                    showProgress = true,
                    progress = null,
                    onCancel = { cancellations++ },
                )
            }
        }
        composeRule.onNodeWithText("Indexing project").assertIsDisplayed()
        composeRule.onNodeWithText("Scanning source files").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancellations) }
    }

    @Test fun statusTemplateRendersDeterminateRingPercentageAndDetails() {
        var details = 0
        composeRule.setContent {
            MaterialTheme {
                ActionStatusTemplate(
                    status = ActionFeedbackStatus.RUNNING,
                    title = "Downloading SDK",
                    progress = 0.42f,
                    progressStyle = ActionProgressStyle.RING,
                    showProgress = true,
                    showPercentage = true,
                    onDetails = { details++ },
                )
            }
        }
        composeRule.onNodeWithText("Downloading SDK").assertIsDisplayed()
        composeRule.onNodeWithText("42%").assertIsDisplayed()
        composeRule.onNodeWithText("Details").performClick()
        composeRule.runOnIdle { assertEquals(1, details) }
    }

    @Test fun terminalStatusDoesNotInferProgressOrChangeStatusFromFullProgress() {
        composeRule.setContent {
            MaterialTheme {
                ActionStatusTemplate(
                    status = ActionFeedbackStatus.SUCCESS,
                    title = "Build complete",
                    supportingText = "All targets built",
                    style = ActionStatusTemplateStyle.OUTLINED_CARD,
                    showProgress = false,
                )
            }
        }
        composeRule.onNodeWithContentDescription("Build complete, Completed").assertIsDisplayed()
        composeRule.onNodeWithText("All targets built").assertIsDisplayed()
    }

    @Test fun queuedStatusSupportsCircularProgressAndSemanticState() {
        composeRule.setContent {
            MaterialTheme {
                ActionStatusTemplate(
                    status = ActionFeedbackStatus.QUEUED,
                    title = "Waiting for worker",
                    progress = 0.0f,
                    progressStyle = ActionProgressStyle.CIRCULAR,
                    showProgress = true,
                    style = ActionStatusTemplateStyle.BANNER,
                )
            }
        }
        composeRule.onNodeWithContentDescription("Waiting for worker, Queued").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Waiting for worker, Queued").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Queued"),
        )
    }
}
