package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.ActionMessageCard
import com.zerostudio.idea.actions.compose.components.ActionMessageStyle
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicator
import com.zerostudio.idea.actions.compose.components.ActionStatusIndicatorStyle
import com.zerostudio.idea.actions.core.result.ActionMessage
import org.junit.Rule
import org.junit.Test

class ActionFeedbackComponentsTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun statusIndicatorExposesLabelAndStateSemantics() {
        composeRule.setContent {
            MaterialTheme {
                ActionStatusIndicator(
                    status = ActionFeedbackStatus.SUCCESS,
                    style = ActionStatusIndicatorStyle.BADGE,
                    label = "Build completed",
                )
            }
        }
        composeRule.onNodeWithContentDescription("Build completed").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Build completed").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Completed"),
        )
    }

    @Test fun customFeedbackPaletteIsAcceptedByMessageSurface() {
        val colors = ActionFeedbackColors(Color.Green, Color.Yellow, Color.Red, Color.Blue, Color.Gray)
        composeRule.setContent {
            MaterialTheme {
                ActionMessageCard(
                    message = ActionMessage("Remote host rejected the request", ActionMessage.Severity.ERROR),
                    title = "Connection failed",
                    style = ActionMessageStyle.CARD,
                    colors = colors,
                )
            }
        }
        composeRule.onNodeWithText("Connection failed").assertIsDisplayed()
        composeRule.onNodeWithText("Remote host rejected the request").assertIsDisplayed()
    }
}
