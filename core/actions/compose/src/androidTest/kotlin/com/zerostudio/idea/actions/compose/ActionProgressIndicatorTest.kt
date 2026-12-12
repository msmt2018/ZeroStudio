package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assert
import androidx.compose.ui.semantics.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import org.junit.Rule
import org.junit.Test

class ActionProgressIndicatorTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun determinateProgressRendersLabelPercentageAndSupportingText() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(
                    progress = 0.42f,
                    label = "Indexing project",
                    supportingText = "Scanning source files",
                )
            }
        }

        composeRule.onNodeWithContentDescription("Indexing project").assertExists()
        composeRule.onNodeWithText("42%").assertExists()
        composeRule.onNodeWithText("Scanning source files").assertExists()
    }

    @Test
    fun indeterminateProgressExposesProgressStateWithoutPercentage() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(
                    progress = null,
                    label = "Connecting",
                    supportingText = "Waiting for the remote host",
                )
            }
        }

        composeRule.onNodeWithContentDescription("Connecting").assertExists()
        composeRule.onNodeWithContentDescription("Connecting").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "In progress"),
        )
        composeRule.onNodeWithText("Waiting for the remote host").assertExists()
    }
}
