package com.zerostudio.idea.actions.compose

import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionNavigationDrawer
import com.zerostudio.idea.actions.compose.components.ActionNavigationDrawerType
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

@OptIn(ExperimentalMaterial3Api::class)
class ActionNavigationDrawerTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun permanentDrawerRendersOnlyVisibleNavigationActionsAndDispatchesSelection() {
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
                ActionNavigationDrawer(
                    snapshot = snapshot(dashboard, toolbarOnly, hidden),
                    onAction = { invoked = it.definition.id.value },
                    type = ActionNavigationDrawerType.PERMANENT,
                    content = { Text("Screen content") },
                )
            }
        }

        composeRule.onNodeWithText("Dashboard").assertExists().assertIsSelected().performClick()
        composeRule.onNodeWithText("Toolbar only").assertDoesNotExist()
        composeRule.onNodeWithText("Hidden destination").assertDoesNotExist()
        composeRule.onNodeWithText("Screen content").assertExists()
        composeRule.runOnIdle { assertEquals("dashboard", invoked) }
    }

    @Test
    fun modalDrawerUsesTheHostOwnedDrawerState() {
        val dashboard = actionNode(
            id = "dashboard",
            title = "Dashboard",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationDrawer(
                    snapshot = snapshot(dashboard),
                    onAction = {},
                    type = ActionNavigationDrawerType.MODAL,
                    drawerState = rememberDrawerState(DrawerValue.Open),
                    content = { Text("Screen content") },
                )
            }
        }

        composeRule.onNodeWithText("Dashboard").assertExists()
    }

    @Test
    fun dismissibleDrawerUsesTheHostOwnedDrawerState() {
        val dashboard = actionNode(
            id = "dashboard",
            title = "Dashboard",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationDrawer(
                    snapshot = snapshot(dashboard),
                    onAction = {},
                    type = ActionNavigationDrawerType.DISMISSIBLE,
                    drawerState = rememberDrawerState(DrawerValue.Open),
                    content = { Text("Screen content") },
                )
            }
        }

        composeRule.onNodeWithText("Dashboard").assertExists()
    }

    @Test
    fun disabledAncestorDisablesDescendantNavigationActions() {
        val child = actionNode(
            id = "settings",
            title = "Settings",
            surfaces = setOf(ActionSurface.NAVIGATION),
        )
        val group = ResolvedActionTreeNode.Group(
            id = ActionNodeId("admin.group"),
            title = "Administration",
            enabled = false,
            children = listOf(child),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationDrawer(
                    snapshot = snapshotNodes(group),
                    onAction = {},
                    type = ActionNavigationDrawerType.PERMANENT,
                    content = { Text("Content") },
                )
            }
        }

        composeRule.onNodeWithText("Administration").assertExists()
        composeRule.onNodeWithText("Settings").assertIsNotEnabled()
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
