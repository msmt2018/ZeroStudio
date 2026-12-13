package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionAuxiliaryComponentsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun countBadgeCapsVisibleValueAndRetainsFullAccessibleMeaning() {
        composeRule.setContent {
            MaterialTheme {
                ActionBadge(
                    style = ActionBadgeStyle.COUNT,
                    count = 124,
                    maxCount = 99,
                    contentDescription = "124 unread notifications",
                    status = ActionFeedbackStatus.WARNING,
                )
            }
        }

        composeRule.onNodeWithText("99+").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("124 unread notifications").assertIsDisplayed()
    }

    @Test
    fun dotBadgeRequiresAndPublishesAccessibleDescription() {
        composeRule.setContent {
            MaterialTheme {
                ActionBadge(
                    style = ActionBadgeStyle.DOT,
                    contentDescription = "New updates available",
                    status = ActionFeedbackStatus.INFO,
                )
            }
        }

        composeRule.onNodeWithContentDescription("New updates available").assertIsDisplayed()
    }

    @Test
    fun progressItemRendersResolvedProgressAndDispatchesOnlyThroughHostCallback() {
        var dispatches = 0
        val node = actionNode(
            id = "transfer.upload",
            title = "Upload archive",
            state = ActionState(progress = 0.42f, progressText = "42% complete"),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionProgressItem(
                    node = node,
                    onClick = { dispatches++ },
                    progressStyle = ActionProgressStyle.LINEAR,
                    feedbackStatus = ActionFeedbackStatus.RUNNING,
                )
            }
        }

        composeRule.onNodeWithText("Upload archive").assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.onNodeWithText("42% complete").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(1, dispatches) }
    }

    @Test
    fun loadingProgressItemExposesOnlyExplicitHostCancellationAction() {
        var cancellations = 0
        val node = actionNode(
            id = "build.package",
            title = "Building package",
            state = ActionState(loading = true, progressText = "Preparing compiler"),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionProgressItem(
                    node = node,
                    onClick = {},
                    onCancel = { cancellations++ },
                    progressStyle = ActionProgressStyle.CIRCULAR,
                )
            }
        }

        composeRule.onNodeWithText("Building package").assertIsDisplayed().assertIsNotEnabled()
        composeRule.onNodeWithText("Cancel").assertIsDisplayed().assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, cancellations) }
    }

    @Test
    fun statusItemUsesExplicitHostStatusAndCanBeReadOnly() {
        val node = actionNode(
            id = "sync.workspace",
            title = "Workspace sync",
            state = ActionState(subtitle = "All files are up to date"),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionStatusItem(
                    node = node,
                    status = ActionFeedbackStatus.SUCCESS,
                    statusStyle = ActionStatusIndicatorStyle.BADGE,
                    statusLabel = "Synced",
                )
            }
        }

        composeRule.onNodeWithText("Workspace sync").assertIsDisplayed()
        composeRule.onNodeWithText("All files are up to date").assertIsDisplayed()
        composeRule.onNodeWithText("Synced").assertIsDisplayed()
    }

    @Test
    fun enabledSubmenuItemEmitsOpenIntentExactlyOnce() {
        var opens = 0
        val submenu = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("project.file.operations"),
            title = "File operations",
            enabled = true,
            children = listOf(actionNode("file.rename", "Rename", ActionState())),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionSubmenuItem(node = submenu, onOpen = { opens++ })
            }
        }

        composeRule.onNodeWithText("File operations").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertEquals(1, opens) }
    }

    @Test
    fun submenuItemPropagatesAncestorDisabledStateAndReturnsOpenIntent() {
        var opens = 0
        val submenu = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("project.file.operations"),
            title = "File operations",
            enabled = true,
            children = listOf(
                actionNode(
                    id = "file.rename",
                    title = "Rename",
                    state = ActionState(),
                ),
            ),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionSubmenuItem(
                    node = submenu,
                    onOpen = { opens++ },
                    ancestorsEnabled = false,
                )
            }
        }

        composeRule.onNodeWithText("File operations")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.Button))
        composeRule.runOnIdle { assertEquals(0, opens) }
    }

    private fun actionNode(
        id: String,
        title: String,
        state: ActionState,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("auxiliary.components.test"),
            title = title,
            surfaces = setOf(ActionSurface.OVERFLOW_MENU),
        ),
        state = state,
        order = 0,
    )
}
