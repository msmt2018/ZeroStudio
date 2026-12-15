package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionContentStatePanel
import com.zerostudio.idea.actions.compose.components.ActionContentStateStyle
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionContentStateTemplatesTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun emptyStateRendersContentAndHostOwnedCreateAction() {
        var invocations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionEmptyStateTemplate(
                    title = "No projects",
                    supportingText = "Create a project to get started.",
                    primaryActionLabel = "Create project",
                    onPrimaryAction = { invocations++ },
                    style = ActionContentStateStyle.OUTLINED_CARD,
                )
            }
        }
        composeRule.onNodeWithText("No projects").assertIsDisplayed()
        composeRule.onNodeWithText("Empty").assertIsDisplayed()
        composeRule.onNodeWithText("Create project").performClick()
        composeRule.runOnIdle { assertEquals(1, invocations) }
    }

    @Test
    fun loadingStateRendersDeterminateProgressAndCancellation() {
        var cancellations = 0
        composeRule.setContent {
            MaterialTheme {
                ActionLoadingStateTemplate(
                    title = "Downloading",
                    supportingText = "Fetching archive",
                    progress = 0.42f,
                    progressStyle = ActionProgressStyle.RING,
                    onCancel = { cancellations++ },
                )
            }
        }
        composeRule.onNodeWithText("Downloading").assertIsDisplayed()
        composeRule.onNodeWithText("42%").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancellations) }
    }

    @Test
    fun errorStateEmitsRetryIntentWithoutOwningRetryExecution() {
        var retries = 0
        composeRule.setContent {
            MaterialTheme {
                ActionErrorStateTemplate(
                    title = "Unable to load",
                    supportingText = "The request failed.",
                    onRetry = { retries++ },
                )
            }
        }
        composeRule.onNodeWithText("Error").assertIsDisplayed()
        composeRule.onNodeWithText("Retry").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun permissionOfflineAndReadOnlyStatesExposeExplicitHostCallbacks() {
        var permissionRequests = 0
        var retries = 0
        var editRequests = 0
        composeRule.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column {
                    ActionPermissionStateTemplate(
                        title = "Storage access required",
                        onRequestPermission = { permissionRequests++ },
                    )
                    ActionOfflineStateTemplate(
                        title = "No network connection",
                        onRetry = { retries++ },
                    )
                    ActionReadOnlyStateTemplate(
                        title = "Project is read only",
                        onRequestEdit = { editRequests++ },
                    )
                }
            }
        }
        composeRule.onNodeWithText("Permission required").assertIsDisplayed()
        composeRule.onNodeWithText("Grant access").performClick()
        composeRule.onNodeWithText("Try again").performClick()
        composeRule.onNodeWithText("Request edit access").performClick()
        composeRule.runOnIdle {
            assertEquals(1, permissionRequests)
            assertEquals(1, retries)
            assertEquals(1, editRequests)
        }
    }

    @Test
    fun inlineLoadingSupportsIndeterminateDotsAndLocalizedStateLabel() {
        composeRule.setContent {
            MaterialTheme {
                ActionContentStatePanel(
                    kind = com.zerostudio.idea.actions.compose.components.ActionContentStateKind.LOADING,
                    title = "Preparing",
                    style = ActionContentStateStyle.INLINE,
                    progressStyle = ActionProgressStyle.DOTS,
                    stateLabel = "Preparing task",
                )
            }
        }
        composeRule.onNodeWithText("Preparing").assertIsDisplayed()
        composeRule.onNodeWithText("Preparing task").assertIsDisplayed()
    }
}
