package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsProperties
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
        composeRule.onNodeWithContentDescription("Indexing project").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "42 percent",
            ),
        )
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
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "In progress",
            ),
        )
        composeRule.onNodeWithText("Waiting for the remote host").assertExists()
        composeRule.onNodeWithText("%").assertDoesNotExist()
    }

    @Test
    fun percentageCanBeHiddenWithoutChangingDeterminateSemantics() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(
                    progress = 1f,
                    label = "Complete",
                    showPercentage = false,
                )
            }
        }

        composeRule.onNodeWithContentDescription("Complete").assertExists()
        composeRule.onNodeWithText("100%").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Complete").assert(
            SemanticsMatcher.expectValue(
                SemanticsProperties.StateDescription,
                "100 percent",
            ),
        )
    }
}
