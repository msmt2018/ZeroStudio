package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionFeedbackGlyph
import com.zerostudio.idea.actions.compose.components.ActionFeedbackGlyphStyle
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import org.junit.Rule
import org.junit.Test

class ActionFeedbackGlyphTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun glyphExposesAccessibleLabelAndAuthoritativeStateDescription() {
        composeRule.setContent {
            MaterialTheme {
                ActionFeedbackGlyph(
                    status = ActionFeedbackStatus.SUCCESS,
                    style = ActionFeedbackGlyphStyle.FILLED,
                    label = "Build completed",
                )
            }
        }

        composeRule.onNodeWithContentDescription("Build completed")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.StateDescription,
                    "Completed successfully",
                ),
            )
    }

    @Test
    fun customPaletteAndExplicitColorOverrideAreAccepted() {
        val palette = ActionFeedbackColors(
            success = Color.Green,
            warning = Color.Yellow,
            error = Color.Red,
            info = Color.Blue,
            neutral = Color.Gray,
        )
        composeRule.setContent {
            MaterialTheme {
                ActionFeedbackGlyph(
                    status = ActionFeedbackStatus.ERROR,
                    colors = palette,
                    color = Color.Magenta,
                    style = ActionFeedbackGlyphStyle.OUTLINED,
                    label = "Custom failure",
                )
            }
        }

        composeRule.onNodeWithContentDescription("Custom failure").assertIsDisplayed()
    }

    @Test
    fun everyFeedbackStateIncludingRunningArcProvidesSemantics() {
        ActionFeedbackStatus.entries.forEach { status ->
            val label = "feedback-" + status.name
            composeRule.setContent {
                MaterialTheme {
                    ActionFeedbackGlyph(status = status, label = label)
                }
            }
            composeRule.onNodeWithContentDescription(label).assertIsDisplayed()
        }
    }
}
