package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionNavigationBar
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
import org.junit.Rule
import org.junit.Test

class ActionNavigationBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun rendersOnlyVisibleNavigationActionsAndDispatchesSelectedDestination() {
        val dashboard = actionNode(
            id = "dashboard",
            title = "Dashboard",
            surfaces = setOf(ActionSurface.NAVIGATION),
            state = ActionState(checked = true),
        )
        val toolbarOnly = actionNode(
            id = "toolbar",
            title = "Toolbar only",
            surfaces = setOf(ActionSurface.TOOLBAR),
        )
        val hidden = actionNode(
            id = "hidden",
            title = "Hidden destination",
            surfaces = setOf(ActionSurface.NAVIGATION),
            state = ActionState(visible = false),
        )
        var invoked: String? = null

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationBar(
                    snapshot = snapshot(dashboard, toolbarOnly, hidden),
                    onAction = { invoked = it.definition.id.value },
                )
            }
        }

        composeRule.onNodeWithText("Dashboard").assertIsSelected().performClick()
        composeRule.onNodeWithText("Toolbar only").assertDoesNotExist()
        composeRule.onNodeWithText("Hidden destination").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("navigation.dashboard", invoked) }
    }

    @Test
    fun disabledAncestorDisablesDescendantAndPreventsDispatch() {
        val settings = actionNode(
            id = "settings",
            title = "Settings",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )
        val group = ResolvedActionTreeNode.Group(
            id = ActionNodeId("administration.group"),
            title = "Administration",
            enabled = false,
            children = listOf(settings),
            order = 0,
        )
        var invoked = false

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationBar(
                    snapshot = snapshotNodes(group),
                    onAction = { invoked = true },
                )
            }
        }

        composeRule.onNodeWithText("Settings").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(false, invoked) }
    }

    @Test
    fun submenuActionsAreFlattenedInStableTreeOrder() {
        val first = actionNode(
            id = "files",
            title = "Files",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )
        val second = actionNode(
            id = "search",
            title = "Search",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )
        val submenu = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("workspace.submenu"),
            title = "Workspace",
            enabled = true,
            children = listOf(first, second),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationBar(
                    snapshot = snapshotNodes(submenu),
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("Files").assertExists()
        composeRule.onNodeWithText("Search").assertExists()
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface>,
        state: ActionState = ActionState(),
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId("navigation.$id"),
            providerId = ActionProviderId("navigation.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = state,
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode.Action) = snapshotNodes(*nodes)

    private fun snapshotNodes(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("navigation.test"),
        contextId = ActionContextId("navigation.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
