package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
class NavigationSurfaceTemplatesTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun permanentDrawerTemplateRendersHostContentAndDispatchesResolvedDestination() {
        val home = action("home", "Home", checked = true)
        val settings = action("settings", "Settings")
        var dispatched: ActionId? = null

        composeRule.setContent {
            MaterialTheme {
                NavigationDrawerTemplate(
                    snapshot = snapshot(home, settings),
                    onAction = { dispatched = it.definition.id },
                    type = ActionNavigationDrawerType.PERMANENT,
                    content = { Text("Main content") },
                    header = { Text("Workspace") },
                    footer = { Text("Account") },
                )
            }
        }

        composeRule.onAllNodesWithText("Workspace").assertExists()
        composeRule.onAllNodesWithText("Home").assertIsSelected()
        composeRule.onAllNodesWithText("Main content").assertExists()
        composeRule.onAllNodesWithText("Account").assertExists()
        composeRule.onAllNodesWithText("Settings").performClick()
        composeRule.runOnIdle { assertEquals(ActionId("navigation.settings"), dispatched) }
    }

    @Test
    fun modalDrawerTemplateUsesHoistedDrawerState() {
        val home = action("home", "Home")

        composeRule.setContent {
            MaterialTheme {
                NavigationDrawerTemplate(
                    snapshot = snapshot(home),
                    onAction = {},
                    type = ActionNavigationDrawerType.MODAL,
                    drawerState = rememberDrawerState(DrawerValue.Open),
                    content = { Text("Modal content") },
                )
            }
        }

        composeRule.onAllNodesWithText("Home").assertExists()
        composeRule.onAllNodesWithText("Modal content").assertExists()
    }

    @Test
    fun railTemplateProjectsSelectionAndBlocksDisabledAncestorActions() {
        val home = action("home", "Home", checked = true)
        val restricted = action("restricted", "Restricted")
        val disabledGroup = ResolvedActionTreeNode.Group(
            id = ActionNodeId("restricted.group"),
            title = "Restricted section",
            enabled = false,
            children = listOf(restricted),
            order = 1,
        )
        var dispatched: ActionId? = null

        composeRule.setContent {
            MaterialTheme {
                NavigationRailTemplate(
                    snapshot = snapshotNodes(home, disabledGroup),
                    onAction = { dispatched = it.definition.id },
                    alwaysShowLabel = true,
                    header = { Text("Navigation") },
                    footer = { Text("Rail footer") },
                )
            }
        }

        composeRule.onAllNodesWithText("Navigation").assertExists()
        composeRule.onAllNodesWithText("Home").assertIsSelected()
        composeRule.onAllNodesWithText("Restricted").assertIsNotEnabled().performClick()
        composeRule.onAllNodesWithText("Rail footer").assertExists()
        composeRule.runOnIdle { assertEquals(null, dispatched) }
    }

    @Test
    fun railTemplateExcludesActionsOutsideNavigationSurfaceAndInvisibleActions() {
        val home = action("home", "Home", checked = true)
        val toolbar = action("toolbar", "Toolbar", surfaces = setOf(ActionSurface.TOOLBAR))
        val hidden = action("hidden", "Hidden", state = ActionState(visible = false))

        composeRule.setContent {
            MaterialTheme {
                NavigationRailTemplate(
                    snapshot = snapshot(home, toolbar, hidden),
                    onAction = {},
                )
            }
        }

        composeRule.onAllNodesWithText("Home").assertExists()
        composeRule.onAllNodesWithText("Toolbar").assertCountEquals(0)
        composeRule.onAllNodesWithText("Hidden").assertCountEquals(0)
    }

    private fun action(
        id: String,
        title: String,
        surfaces: Set<ActionSurface> = setOf(ActionSurface.NAVIGATION),
        checked: Boolean = false,
        state: ActionState = ActionState(checked = checked),
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId("navigation.$id"),
            providerId = ActionProviderId("navigation.templates.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = state,
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode.Action) = snapshotNodes(*nodes)

    private fun snapshotNodes(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("navigation.templates.test"),
        contextId = ActionContextId("navigation.templates.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
