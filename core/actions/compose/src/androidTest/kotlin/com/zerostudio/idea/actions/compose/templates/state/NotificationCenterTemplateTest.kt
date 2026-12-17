package com.zerostudio.idea.actions.compose.templates.state

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionNotificationCenterStyle
import com.zerostudio.idea.actions.compose.components.ActionNotificationEntry
import com.zerostudio.idea.actions.core.result.ActionMessage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class NotificationCenterTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun templateForwardsSnapshotExpansionAndDismissIntents() {
        val entries = listOf(
            ActionNotificationEntry("first", ActionMessage("First result", ActionMessage.Severity.SUCCESS)),
            ActionNotificationEntry("second", ActionMessage("Second result", ActionMessage.Severity.ERROR)),
        )
        var dismissed: String? = null
        var expanded: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                NotificationCenterTemplate(
                    notifications = entries,
                    title = "Operation messages",
                    style = ActionNotificationCenterStyle.BANNER,
                    maxVisibleItems = 1,
                    onDismiss = { dismissed = it },
                    onExpandedChange = { expanded = it },
                    actionContent = { Text("Details: ${it.id}") },
                )
            }
        }

        composeRule.onNodeWithText("First result").assertIsDisplayed()
        composeRule.onNodeWithText("Details: first").assertIsDisplayed()
        composeRule.onNodeWithText("Show 1 more").performClick()
        composeRule.runOnIdle { assertEquals(true, expanded) }
        composeRule.onNodeWithText("Dismiss").performClick()
        composeRule.runOnIdle { assertEquals("first", dismissed) }
    }
}
