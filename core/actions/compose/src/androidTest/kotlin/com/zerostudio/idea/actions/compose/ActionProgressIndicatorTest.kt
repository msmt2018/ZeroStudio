package com.zerostudio.idea.actions.compose

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.components.ActionProgressIndicator
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import org.junit.Rule
import org.junit.Test

class ActionProgressIndicatorTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun linearDeterminateProgressRendersLabelPercentageAndSupportingText() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(0.42f, label = "Indexing project", supportingText = "Scanning source files")
            }
        }
        composeRule.onNodeWithContentDescription("Indexing project").assertExists()
        composeRule.onNodeWithText("42%").assertExists()
        composeRule.onNodeWithText("Scanning source files").assertExists()
        composeRule.onNodeWithContentDescription("Indexing project").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "42 percent"),
        )
    }

    @Test fun indeterminateProgressExposesProgressStateWithoutPercentage() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(null, label = "Connecting", supportingText = "Waiting for the remote host")
            }
        }
        composeRule.onNodeWithContentDescription("Connecting").assertExists()
        composeRule.onNodeWithContentDescription("Connecting").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "In progress"),
        )
        composeRule.onNodeWithText("Waiting for the remote host").assertExists()
    }

    @Test fun percentageCanBeHiddenWithoutChangingDeterminateSemantics() {
        composeRule.setContent { MaterialTheme { ActionProgressIndicator(1f, label = "Complete", showPercentage = false) } }
        composeRule.onNodeWithContentDescription("Complete").assertExists()
        composeRule.onNodeWithContentDescription("Complete").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "100 percent"),
        )
    }

    @Test fun circularAndRingStylesExposeDeterminateProgressAndCenterPercentage() {
        composeRule.setContent {
            MaterialTheme {
                Row {
                    ActionProgressIndicator(0.72f, style = ActionProgressStyle.CIRCULAR, label = "Circular", indicatorSize = 48.dp)
                    ActionProgressIndicator(0.64f, style = ActionProgressStyle.RING, label = "Ring", indicatorSize = 48.dp)
                }
            }
        }
        composeRule.onNodeWithText("72").assertExists()
        composeRule.onNodeWithText("64%").assertExists()
        composeRule.onNodeWithContentDescription("Circular").assertExists()
        composeRule.onNodeWithContentDescription("Ring").assertExists()
    }

    @Test fun dotsStyleSupportsDeterminateMinimalFeedback() {
        composeRule.setContent {
            MaterialTheme {
                ActionProgressIndicator(0.5f, style = ActionProgressStyle.DOTS, label = "Preparing", dotCount = 4)
            }
        }
        composeRule.onNodeWithContentDescription("Preparing").assertExists()
        composeRule.onNodeWithText("50%").assertExists()
    }
}
