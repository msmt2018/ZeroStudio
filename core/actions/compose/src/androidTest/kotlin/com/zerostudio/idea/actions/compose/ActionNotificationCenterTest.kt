package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionNotificationCenter
import com.zerostudio.idea.actions.compose.components.ActionNotificationCenterStyle
import com.zerostudio.idea.actions.compose.components.ActionNotificationEntry
import com.zerostudio.idea.actions.core.result.ActionMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionNotificationCenterTest {
    @get:Rule val composeRule = createComposeRule()

    private fun notifications() = listOf(
        ActionNotificationEntry("build", ActionMessage("Build completed", ActionMessage.Severity.SUCCESS), "Build", unread = true),
        ActionNotificationEntry("sync", ActionMessage("Sync needs attention", ActionMessage.Severity.WARNING), "Synchronization", unread = true),
        ActionNotificationEntry("index", ActionMessage("Indexing started", ActionMessage.Severity.INFO), "Indexing"),
    )

    @Test
    fun preservesHostOrderAndReportsUnreadCount() {
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = notifications(),
                    title = "Notifications",
                    style = ActionNotificationCenterStyle.STACKED,
                )
            }
        }

        composeRule.onNodeWithText("Notifications").assertIsDisplayed()
        composeRule.onNodeWithText("Build completed").assertIsDisplayed()
        composeRule.onNodeWithText("Sync needs attention").assertIsDisplayed()
        composeRule.onNodeWithText("Indexing started").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("2 unread notifications").assertIsDisplayed()
    }

    @Test
    fun collapsedAndExpandedProjectionIsControlledByHost() {
        var expanded by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = notifications(),
                    expanded = expanded,
                    maxVisibleItems = 2,
                    onExpandedChange = { expanded = it },
                )
            }
        }

        composeRule.onNodeWithText("Build completed").assertIsDisplayed()
        composeRule.onNodeWithText("Sync needs attention").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Indexing started").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Show 1 more").performClick()
        composeRule.runOnIdle { assertTrue(expanded) }
        composeRule.onNodeWithText("Indexing started").assertIsDisplayed()
        composeRule.onNodeWithText("Show less").performClick()
        composeRule.runOnIdle { assertTrue(!expanded) }
        assertTrue(composeRule.onAllNodesWithText("Indexing started").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun dismissIntentUsesStableHostNotificationId() {
        var dismissedId: String? = null
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = notifications().take(1),
                    onDismiss = { dismissedId = it },
                    dismissLabel = "Remove notification",
                )
            }
        }

        composeRule.onNodeWithText("Remove notification").performClick()
        composeRule.runOnIdle { assertEquals("build", dismissedId) }
    }

    @Test
    fun stylePaletteAndPerEntryActionSlotAreForwarded() {
        val palette = ActionFeedbackColors(Color.Green, Color.Yellow, Color.Red, Color.Blue, Color.Gray)
        var actionId: String? = null
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = notifications().take(1),
                    style = ActionNotificationCenterStyle.COMPACT,
                    feedbackColors = palette,
                    actionContent = { entry ->
                        androidx.compose.material3.TextButton(onClick = { actionId = entry.id }) {
                            androidx.compose.material3.Text("Open notification")
                        }
                    },
                )
            }
        }

        composeRule.onNodeWithText("Open notification").performClick()
        composeRule.runOnIdle { assertEquals("build", actionId) }

    }

    @Test
    fun inlineDensityPreservesEveryVisibleMessage() {
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = notifications().take(2),
                    style = ActionNotificationCenterStyle.INLINE,
                )
            }
        }

        composeRule.onNodeWithText("Build completed").assertIsDisplayed()
        composeRule.onNodeWithText("Sync needs attention").assertIsDisplayed()
    }

    @Test
    fun emptySlotOverridesFallbackMessage() {
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = emptyList(),
                    emptyMessage = "Fallback empty copy",
                    emptyContent = {
                        androidx.compose.material3.Text("Custom empty presentation")
                    },
                )
            }
        }

        composeRule.onNodeWithText("Custom empty presentation").assertIsDisplayed()
        assertTrue(composeRule.onAllNodesWithText("Fallback empty copy").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun notificationEntryRequiresStableIdentityAndNonblankTitle() {
        val message = ActionMessage("Build completed", ActionMessage.Severity.SUCCESS)
        assertThrows(IllegalArgumentException::class.java) {
            ActionNotificationEntry("", message)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ActionNotificationEntry("build", message, title = " ")
        }
    }

    @Test
    fun emptyCenterUsesLocalizedHostCopyOrCustomContent() {
        composeRule.setContent {
            MaterialTheme {
                ActionNotificationCenter(
                    notifications = emptyList(),
                    emptyMessage = "Nothing to report",
                )
            }
        }
        composeRule.onNodeWithText("Nothing to report").assertIsDisplayed()
    }
}
