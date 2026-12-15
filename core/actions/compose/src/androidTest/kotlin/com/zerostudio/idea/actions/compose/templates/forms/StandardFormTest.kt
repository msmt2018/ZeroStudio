package com.zerostudio.idea.actions.compose.templates.forms

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import com.zerostudio.idea.actions.compose.components.*

class StandardFormTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun rendersGroupedFieldsValidationAndHostSubmission() {
        var submitted = false
        var cancelled = false
        composeRule.setContent {
            MaterialTheme {
                StandardForm(
                    title = "Create project",
                    supportingText = "Configure the new project",
                    sections = listOf(ActionFormSection("general", "General", fields = listOf(
                        ActionFormField("name", "Project name", required = true,
                            validationMessage = "A name is required") { enabled ->
                            OutlinedTextField("", {}, enabled = enabled, label = { Text("Name input") })
                        },
                    ))),
                    onSubmit = { submitted = true },
                    onSecondaryAction = { cancelled = true },
                    header = { Text("Header") }, footer = { Text("Footer") },
                    style = ActionFormStyle.OUTLINED_CARD,
                )
            }
        }
        composeRule.onNodeWithText("Create project").assertIsDisplayed()
        composeRule.onNodeWithText("General").assertIsDisplayed()
        composeRule.onNodeWithText("Project name").assertIsDisplayed()
        composeRule.onNodeWithText("A name is required").assertIsDisplayed()
        composeRule.onNodeWithText("Header").assertIsDisplayed()
        composeRule.onNodeWithText("Footer").assertIsDisplayed()
        composeRule.onNodeWithText("Submit").performClick()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertTrue(submitted && cancelled) }
    }

    @Test fun invalidAndDisabledFormBlocksSubmissionAndDisablesSlots() {
        var enabledInSlot: Boolean? = null
        var submitCalls = 0
        composeRule.setContent {
            MaterialTheme {
                StandardForm(
                    "Import",
                    listOf(ActionFormSection("source", "Source", fields = listOf(
                        ActionFormField("path", "Path") { enabled ->
                            enabledInSlot = enabled
                            OutlinedTextField("rom.zip", {}, enabled = enabled)
                        },
                    ))),
                    onSubmit = { submitCalls++ }, formEnabled = false, isValid = false,
                )
            }
        }
        composeRule.onNodeWithText("Submit").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(false, enabledInSlot); assertEquals(0, submitCalls) }
    }

    @Test fun activeSubmissionUsesSharedRingProgressAndHostCancellation() {
        var cancelCalls = 0
        composeRule.setContent {
            MaterialTheme {
                StandardForm(
                    "Downloading", emptyList(), onSubmit = { error("Must remain disabled") },
                    isSubmitting = true, submissionProgress = 0.42f,
                    submissionStatusText = "Downloading image",
                    onCancelSubmission = { cancelCalls++ }, progressStyle = ActionProgressStyle.RING,
                )
            }
        }
        composeRule.onNodeWithText("Downloading image").assertIsDisplayed()
        composeRule.onNodeWithText("42%").assertIsDisplayed()
        composeRule.onNodeWithText("Submit").assertIsNotEnabled()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancelCalls) }
    }

    @Test fun emptyFormAndHostErrorArePresented() {
        composeRule.setContent {
            MaterialTheme {
                StandardForm("No fields", emptyList(), onSubmit = null,
                    formErrorMessage = "Unable to load the form", emptyFieldsLabel = "No input is available")
            }
        }
        composeRule.onNodeWithText("No input is available").assertIsDisplayed()
        composeRule.onNodeWithText("Unable to load the form").assertIsDisplayed()
    }
}
