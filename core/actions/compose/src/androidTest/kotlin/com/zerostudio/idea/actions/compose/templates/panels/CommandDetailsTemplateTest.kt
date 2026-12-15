package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionCommandDetailItem
import com.zerostudio.idea.actions.compose.components.ActionCommandDetailSection
import com.zerostudio.idea.actions.compose.components.ActionCommandExecutionPresentation
import com.zerostudio.idea.actions.compose.components.ActionFeedbackStatus
import com.zerostudio.idea.actions.compose.components.validateActionCommandDetailSections
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

class CommandDetailsTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rendersGroupedDetailsAndHostSlotsAndDispatchesRunIntent() {
        var runCalls = 0
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Export project",
                    description = "Build an archive from the selected project",
                    sections = listOf(
                        ActionCommandDetailSection(
                            "target",
                            "Target",
                            listOf(
                                ActionCommandDetailItem("path", "Output path", "/tmp/project.zip"),
                                ActionCommandDetailItem("format", "Format", "ZIP"),
                            ),
                        ),
                    ),
                    execution = ActionCommandExecutionPresentation(canRun = true),
                    onRun = { runCalls++ },
                    header = { Text("Header slot") },
                    parametersContent = { enabled -> Text(if (enabled) "Typed parameters enabled" else "Typed parameters disabled") },
                    detailsContent = { Text("Additional details") },
                    footer = { Text("Footer slot") },
                )
            }
        }
        composeRule.onNodeWithText("Export project").assertIsDisplayed()
        composeRule.onNodeWithText("Target").assertIsDisplayed()
        composeRule.onNodeWithText("/tmp/project.zip").assertIsDisplayed()
        composeRule.onNodeWithText("Header slot").assertIsDisplayed()
        composeRule.onNodeWithText("Typed parameters enabled").assertIsDisplayed()
        composeRule.onNodeWithText("Additional details").assertIsDisplayed()
        composeRule.onNodeWithText("Footer slot").assertIsDisplayed()
        composeRule.onNodeWithText("Run").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, runCalls) }
    }

    @Test
    fun runningCommandShowsExplicitProgressAndOnlyExposesEnabledCancelIntent() {
        var cancelCalls = 0
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Build",
                    sections = emptyList(),
                    execution = ActionCommandExecutionPresentation(
                        status = ActionFeedbackStatus.RUNNING,
                        progress = 0.42f,
                        progressText = "Compiling Kotlin sources",
                        statusLabel = "Building",
                        canRun = false,
                        canCancel = true,
                    ),
                    progressStyle = ActionProgressStyle.RING,
                    onCancel = { cancelCalls++ },
                    emptyLabel = "No build parameters",
                )
            }
        }
        composeRule.onNodeWithText("Building").assertIsDisplayed()
        composeRule.onNodeWithText("42%").assertIsDisplayed()
        composeRule.onNodeWithText("Compiling Kotlin sources").assertIsDisplayed()
        composeRule.onAllNodesWithText("Run").assertCountEquals(0)
        composeRule.onNodeWithText("Cancel").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, cancelCalls) }
    }

    @Test
    fun hostLoadingAndErrorSlotsOverrideDefaultStateContent() {
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Indexing",
                    sections = emptyList(),
                    execution = ActionCommandExecutionPresentation(
                        status = ActionFeedbackStatus.RUNNING,
                        canRun = false,
                    ),
                    loadingContent = { Text("Host loading surface") },
                    parametersContent = { enabled -> Text(if (enabled) "Fields enabled" else "Fields disabled") },
                    emptyContent = { Text("Host empty surface") },
                )
            }
        }
        composeRule.onNodeWithText("Host loading surface").assertIsDisplayed()
        composeRule.onNodeWithText("Host empty surface").assertIsDisplayed()
        composeRule.onNodeWithText("Fields disabled").assertIsDisplayed()

        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Index failed",
                    sections = emptyList(),
                    execution = ActionCommandExecutionPresentation(
                        status = ActionFeedbackStatus.ERROR,
                        canRun = false,
                    ),
                    errorContent = { Text("Host error diagnostics") },
                )
            }
        }
        composeRule.onNodeWithText("Host error diagnostics").assertIsDisplayed()
    }

    @Test
    fun hostCanExplicitlyOverrideParameterEnabledPolicyDuringExecution() {
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Build parameters",
                    sections = emptyList(),
                    execution = ActionCommandExecutionPresentation(
                        status = ActionFeedbackStatus.RUNNING,
                        canRun = false,
                    ),
                    parametersEnabled = true,
                    parametersContent = { enabled ->
                        Text(if (enabled) "Host enabled parameters" else "Host disabled parameters")
                    },
                )
            }
        }
        composeRule.onNodeWithText("Host enabled parameters").assertIsDisplayed()
    }

    @Test
    fun sensitiveValuesAreRedactedUnlessHostExplicitlyRevealsThem() {
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Connection",
                    sections = listOf(
                        ActionCommandDetailSection(
                            "credentials",
                            "Credentials",
                            listOf(ActionCommandDetailItem(
                                "token", "Access token", "secret-value", sensitive = true,
                            )),
                        ),
                    ),
                    execution = ActionCommandExecutionPresentation(canRun = false),
                )
            }
        }
        composeRule.onNodeWithText("Access token").assertIsDisplayed()
        composeRule.onNodeWithText("••••••••").assertIsDisplayed()
        composeRule.onAllNodesWithText("secret-value").assertCountEquals(0)
    }

    @Test
    fun disabledRunAndCancelCallbacksAreNotInvoked() {
        var runCalls = 0
        var cancelCalls = 0
        composeRule.setContent {
            MaterialTheme {
                CommandDetailsTemplate(
                    title = "Queued command",
                    sections = emptyList(),
                    execution = ActionCommandExecutionPresentation(
                        status = ActionFeedbackStatus.QUEUED,
                        canRun = false,
                        canCancel = false,
                    ),
                    onRun = { runCalls++ },
                    onCancel = { cancelCalls++ },
                )
            }
        }
        composeRule.onNodeWithText("Run").assertIsNotEnabled().performClick()
        composeRule.onNodeWithText("Cancel").assertIsNotEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(0, runCalls)
            assertEquals(0, cancelCalls)
        }
    }

    @Test
    fun runCapabilityIsOptInByDefault() {
        assertFalse(ActionCommandExecutionPresentation().canRun)
    }

    @Test
    fun executionContractRejectsInvalidProgressAndImpossibleCapabilities() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionCommandExecutionPresentation(
                status = ActionFeedbackStatus.RUNNING,
                progress = Float.NaN,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionCommandExecutionPresentation(
                status = ActionFeedbackStatus.SUCCESS,
                progress = 1f,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionCommandExecutionPresentation(
                status = ActionFeedbackStatus.RUNNING,
                canRun = true,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionCommandExecutionPresentation(
                status = ActionFeedbackStatus.IDLE,
                canCancel = true,
            )
        }
    }

    @Test
    fun duplicateSectionAndItemIdsAreRejectedBeforeComposition() {
        assertThrows(IllegalArgumentException::class.java) {
            ActionCommandDetailSection(
                "same",
                "One",
                listOf(
                    ActionCommandDetailItem("item", "A", "one"),
                    ActionCommandDetailItem("item", "B", "two"),
                ),
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateActionCommandDetailSections(
                listOf(
                    ActionCommandDetailSection("a", "A", listOf(ActionCommandDetailItem("x", "X", "1"))),
                    ActionCommandDetailSection("b", "B", listOf(ActionCommandDetailItem("x", "X2", "2"))),
                ),
            )
        }
    }
}
