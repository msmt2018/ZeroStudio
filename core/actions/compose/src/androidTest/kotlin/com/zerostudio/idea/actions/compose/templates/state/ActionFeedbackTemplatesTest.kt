package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionMessageStyle
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.core.result.ActionMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionFeedbackTemplatesTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun messageTemplateRendersSeverityMessageAndHostAction() {
        var invocations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionMessageTemplate(
                    message = ActionMessage("Changes were saved", ActionMessage.Severity.SUCCESS),
                    title = "Saved",
                    style = ActionMessageStyle.BANNER,
                    actionContent = { TextButton(onClick = { invocations++ }) { Text("Open") } },
                )
            }
        }
        composeRule.onNodeWithText("Saved").assertIsDisplayed()
        composeRule.onNodeWithText("Changes were saved").assertIsDisplayed()
        composeRule.onNodeWithText("Open").performClick()
        composeRule.runOnIdle { assertEquals(1, invocations) }
    }

    @Test fun statusTemplateRendersProgressAndCancelCallback() {
        var cancellations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionStatusTemplate(
                    status = ActionFeedbackStatus.RUNNING,
                    title = "Indexing project",
                    supportingText = "Scanning source files",
                    progress = 0.81f,
                    progressStyle = ActionProgressStyle.RING,
                    onCancel = { cancellations++ },
                )
            }
        }
        composeRule.onNodeWithText("Indexing project").assertIsDisplayed()
        composeRule.onNodeWithText("81%").assertIsDisplayed()
        composeRule.onNodeWithText("Scanning source files").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancellations) }
    }
}
