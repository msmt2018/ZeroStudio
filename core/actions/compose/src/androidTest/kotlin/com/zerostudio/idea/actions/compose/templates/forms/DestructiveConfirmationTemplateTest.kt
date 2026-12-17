package com.zerostudio.idea.actions.compose.templates.forms

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DestructiveConfirmationTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun cancelReceivesInitialFocusAndConfirmEmitsOnlyHostIntent() {
        var confirmed = 0
        var dismissed = 0
        composeRule.setContent {
            MaterialTheme {
                DestructiveConfirmationTemplate(
                    visible = true,
                    title = "Delete project",
                    message = "The project and its local metadata will be removed.",
                    riskSummary = "This operation cannot be undone.",
                    onConfirm = { confirmed++ },
                    onDismissRequest = { dismissed++ },
                    confirmLabel = "Delete project",
                )
            }
        }
        composeRule.onNodeWithText("Delete project").assertIsDisplayed()
        composeRule.onNodeWithText("This operation cannot be undone.").assertIsDisplayed()
        composeRule.onNodeWithTag("destructive-confirmation-cancel").assertIsFocused()
        composeRule.onNodeWithTag("destructive-confirmation-confirm").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, confirmed); assertEquals(0, dismissed) }
        composeRule.onNodeWithTag("destructive-confirmation-cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, dismissed) }
    }

    @Test
    fun exactPhraseChallengeBlocksMismatchAndAllowsExactMatch() {
        var input by mutableStateOf("overwrite")
        var confirmed = 0
        composeRule.setContent {
            MaterialTheme {
                DestructiveConfirmationTemplate(
                    visible = true,
                    title = "Overwrite workspace",
                    message = "Existing workspace files will be replaced.",
                    confirmationPhrase = "OVERWRITE",
                    confirmationInput = input,
                    onConfirmationInputChange = { input = it },
                    onConfirm = { confirmed++ },
                    onDismissRequest = {},
                )
            }
        }
        composeRule.onNodeWithTag("destructive-confirmation-confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive-confirmation-input").performTextInput("!")
        composeRule.runOnIdle { assertEquals("overwrite!", input) }
        composeRule.onNodeWithTag("destructive-confirmation-confirm").assertIsNotEnabled()
        composeRule.runOnIdle { input = "OVERWRITE" }
        composeRule.onNodeWithTag("destructive-confirmation-confirm").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, confirmed) }
    }

    @Test
    fun busyStateBlocksConfirmCancelAndDismissalAndShowsProgressFeedback() {
        var confirmed = 0
        var dismissed = 0
        composeRule.setContent {
            MaterialTheme {
                DestructiveConfirmationTemplate(
                    visible = true,
                    title = "Deleting",
                    message = "The host is processing the operation.",
                    isBusy = true,
                    busyMessage = "Removing files",
                    onConfirm = { confirmed++ },
                    onDismissRequest = { dismissed++ },
                )
            }
        }
        composeRule.onNodeWithText("Removing files").assertIsDisplayed()
        composeRule.onNodeWithTag("destructive-confirmation-confirm").assertIsNotEnabled()
        composeRule.onNodeWithTag("destructive-confirmation-cancel").assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(0, confirmed); assertEquals(0, dismissed) }
    }

    @Test
    fun errorDetailsAndFooterAreHostPublishedAndVisible() {
        composeRule.setContent {
            MaterialTheme {
                DestructiveConfirmationTemplate(
                    visible = true,
                    title = "Delete cache",
                    message = "Cached files will be deleted.",
                    errorMessage = "The last attempt failed",
                    detailsContent = { Text("Affected size: 128 MiB") },
                    footer = { Text("The host will retain project settings.") },
                    onConfirm = {},
                    onDismissRequest = {},
                )
            }
        }
        composeRule.onNodeWithText("The last attempt failed").assertIsDisplayed()
        composeRule.onNodeWithText("Affected size: 128 MiB").assertIsDisplayed()
        composeRule.onNodeWithText("The host will retain project settings.").assertIsDisplayed()
    }

    @Test
    fun hiddenDialogDoesNotExposeConfirmationControls() {
        composeRule.setContent {
            MaterialTheme {
                DestructiveConfirmationTemplate(
                    visible = false,
                    title = "Hidden",
                    message = "Not visible",
                    onConfirm = {},
                    onDismissRequest = {},
                )
            }
        }
        assertEquals(0, composeRule.onAllNodesWithTag("destructive-confirmation-confirm").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("destructive-confirmation-cancel").fetchSemanticsNodes().size)
    }
}
