package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionQuickActionRanking
import com.zerostudio.idea.actions.compose.components.ActionQuickActions
import com.zerostudio.idea.actions.compose.components.ActionQuickActionsLabels
import com.zerostudio.idea.actions.compose.templates.menu.QuickActionsTemplate
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test

class ActionQuickActionsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersHostRankedSectionsAndDispatchesOriginalResolvedAction() {
        val frequent = actionNode("frequent", "Frequently used")
        val pinned = actionNode("pinned", "Pinned command")
        val recent = actionNode("recent", "Recently used")
        val ranking = ActionQuickActionRanking(
            pinned = listOf(pinned.id),
            recent = listOf(recent.id),
            frequent = listOf(frequent.id),
        )
        var invoked: String? = null

        composeRule.setContent {
            MaterialTheme {
                QuickActionsTemplate(
                    snapshot = snapshot(frequent, pinned, recent),
                    ranking = ranking,
                    onAction = { invoked = it.definition.id.value },
                )
            }
        }

        composeRule.onNodeWithText("Pinned").assertIsDisplayed()
        composeRule.onNodeWithText("Recent").assertIsDisplayed()
        composeRule.onNodeWithText("Frequent").assertIsDisplayed()
        composeRule.onNodeWithText("Pinned command").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals("quick.pinned", invoked) }
    }

    @Test
    fun ignoresStaleAndIneligibleRankingEntriesAndDeduplicatesAcrossSections() {
        val quick = actionNode("quick", "Quick command")
        val toolbarOnly = actionNode(
            "toolbar",
            "Toolbar command",
            surfaces = setOf(ActionSurface.TOOLBAR),
        )
        val hidden = actionNode("hidden", "Hidden command", state = ActionState(visible = false))
        val ranking = ActionQuickActionRanking(
            pinned = listOf(quick.id, toolbarOnly.id, ActionNodeId("stale.node")),
            recent = listOf(quick.id, hidden.id),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionQuickActions(
                    snapshot = snapshot(quick, toolbarOnly, hidden),
                    ranking = ranking,
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("Quick command").assertIsDisplayed()
        composeRule.onNodeWithText("Toolbar command").assertDoesNotExist()
        composeRule.onNodeWithText("Hidden command").assertDoesNotExist()
        composeRule.onNodeWithText("Recent").assertDoesNotExist()
    }

    @Test
    fun disabledAncestorPreventsActionDispatch() {
        val child = actionNode("child", "Disabled child")
        val disabledGroup = ResolvedActionTreeNode.Group(
            id = ActionNodeId("disabled.group"),
            title = "Disabled group",
            enabled = false,
            children = listOf(child),
            order = 0,
        )
        var invoked = false

        composeRule.setContent {
            MaterialTheme {
                ActionQuickActions(
                    snapshot = snapshotNodes(disabledGroup),
                    ranking = ActionQuickActionRanking(pinned = listOf(child.id)),
                    onAction = { invoked = true },
                )
            }
        }

        composeRule.onNodeWithText("Disabled child")
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(false, invoked) }
    }

    @Test
    fun emptyStateCanBeLocalizedAndReplacedByHostSlot() {
        composeRule.setContent {
            MaterialTheme {
                ActionQuickActions(
                    snapshot = snapshot(),
                    ranking = ActionQuickActionRanking(),
                    onAction = {},
                    labels = ActionQuickActionsLabels(empty = "No commands"),
                    emptyContent = { androidx.compose.material3.Text("Host empty state") },
                )
            }
        }

        composeRule.onNodeWithText("Host empty state").assertIsDisplayed()
        composeRule.onNodeWithText("No commands").assertDoesNotExist()
    }

    @Test
    fun rejectsDuplicateIdsWithinOneRankingBucketAndInvalidLimits() {
        val id = ActionNodeId("duplicate.node")
        assertThrows(IllegalArgumentException::class.java) {
            ActionQuickActionRanking(pinned = listOf(id, id))
        }

        assertThrows(IllegalArgumentException::class.java) {
            composeRule.setContent {
                MaterialTheme {
                    ActionQuickActions(
                        snapshot = snapshot(),
                        ranking = ActionQuickActionRanking(),
                        onAction = {},
                        maxItemsPerSection = 21,
                    )
                }
            }
        }
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface> = setOf(ActionSurface.QUICK_ACTIONS),
        state: ActionState = ActionState(),
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId("quick.$id"),
            providerId = ActionProviderId("quick-actions.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = state,
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = snapshotNodes(*nodes)

    private fun snapshotNodes(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("quick-actions.test"),
        contextId = ActionContextId("quick-actions.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
