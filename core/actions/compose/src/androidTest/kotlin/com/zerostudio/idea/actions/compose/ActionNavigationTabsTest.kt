package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionNavigationTabs
import com.zerostudio.idea.actions.compose.components.ActionNavigationTabsLayout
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

class ActionNavigationTabsTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun fixedTabsRenderOnlyNavigationDestinationsAndUseResolvedSelection() {
        val dashboard = actionNode("dashboard", "Dashboard", checked = true)
        val settings = actionNode("settings", "Settings")
        val toolbar = actionNode("toolbar", "Toolbar", surfaces = setOf(ActionSurface.TOOLBAR))
        val hidden = actionNode("hidden", "Hidden", state = ActionState(visible = false))
        var invoked: String? = null

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationTabs(
                    snapshot = snapshot(dashboard, settings, toolbar, hidden),
                    onAction = { invoked = it.definition.id.value },
                    layout = ActionNavigationTabsLayout.FIXED,
                )
            }
        }

        composeRule.onNodeWithText("Dashboard").assertIsSelected()
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.onNodeWithText("Toolbar").assertDoesNotExist()
        composeRule.onNodeWithText("Hidden").assertDoesNotExist()
        composeRule.runOnIdle { assertEquals("navigation.settings", invoked) }
    }

    @Test
    fun scrollableTabsKeepStableTreeOrderAndSelectedDestination() {
        val first = actionNode("first", "First")
        val selected = actionNode("selected", "Selected", checked = true)
        val last = actionNode("last", "Last")

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationTabs(
                    snapshot = snapshot(first, selected, last),
                    onAction = {},
                    layout = ActionNavigationTabsLayout.SCROLLABLE,
                )
            }
        }

        composeRule.onNodeWithText("Selected").assertIsSelected()
        composeRule.onNodeWithText("First").assertExists()
        composeRule.onNodeWithText("Last").assertExists()
    }

    @Test
    fun overflowKeepsSelectedDestinationVisibleAndDispatchesHiddenDestination() {
        val first = actionNode("first", "First")
        val second = actionNode("second", "Second")
        val selected = actionNode("selected", "Selected", checked = true)
        val last = actionNode("last", "Last")
        var invoked: String? = null

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationTabs(
                    snapshot = snapshot(first, second, selected, last),
                    onAction = { invoked = it.definition.id.value },
                    maximumVisibleTabs = 2,
                    overflowLabel = "More destinations",
                )
            }
        }

        composeRule.onNodeWithText("Selected").assertIsSelected()
        composeRule.onNodeWithText("More destinations").performClick()
        composeRule.onNodeWithText("Last").performClick()
        composeRule.runOnIdle { assertEquals("navigation.last", invoked) }
    }

    @Test
    fun disabledAncestorDisablesOverflowDestinationAndPreventsDispatch() {
        val selected = actionNode("selected", "Selected", checked = true)
        val restricted = actionNode("restricted", "Restricted")
        val group = ResolvedActionTreeNode.Group(
            id = ActionNodeId("restricted.group"),
            title = "Restricted group",
            enabled = false,
            children = listOf(restricted),
            order = 0,
        )
        var invoked = false

        composeRule.setContent {
            MaterialTheme {
                ActionNavigationTabs(
                    snapshot = snapshotNodes(selected, group),
                    onAction = { invoked = true },
                    maximumVisibleTabs = 1,
                )
            }
        }

        composeRule.onNodeWithText("More").performClick()
        composeRule.onNodeWithText("Restricted").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(false, invoked) }
    }

    @Test
    fun rejectsAmbiguousSelectionAndInvalidOverflowLimit() {
        val first = actionNode("first", "First")
        val second = actionNode("second", "Second")

        composeRule.runOnIdle {
            assertThrows(IllegalArgumentException::class.java) {
                composeRule.setContent {
                    MaterialTheme {
                        ActionNavigationTabs(snapshot(first, second), onAction = {})
                    }
                }
            }
        }
        composeRule.runOnIdle {
            assertThrows(IllegalArgumentException::class.java) {
                composeRule.setContent {
                    MaterialTheme {
                        ActionNavigationTabs(
                            snapshot(actionNode("selected", "Selected", checked = true)),
                            onAction = {},
                            maximumVisibleTabs = 51,
                        )
                    }
                }
            }
        }
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface> = setOf(ActionSurface.NAVIGATION),
        checked: Boolean = false,
        state: ActionState = ActionState(checked = checked),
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
        treeId = ActionTreeId("navigation.tabs.test"),
        contextId = ActionContextId("navigation.tabs.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
