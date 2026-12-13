package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

class ActionPanelTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun panelRendersHeaderToolbarBodyAndFooterAndDispatchesResolvedAction() {
        val refresh = actionNode("panel.refresh", "Refresh")
        var dispatched: ActionId? = null
        var closed = 0

        composeRule.setContent {
            MaterialTheme {
                ActionPanelTemplate(
                    title = "Build output",
                    subtitle = "Latest task output",
                    actionSnapshot = snapshot(refresh),
                    onAction = { dispatched = it.definition.id },
                    onClose = { closed++ },
                    footer = { Text("Panel footer") },
                ) {
                    Text("Build completed")
                }
            }
        }

        composeRule.onNodeWithText("Build output").assertIsDisplayed()
        composeRule.onNodeWithText("Latest task output").assertIsDisplayed()
        composeRule.onNodeWithText("Refresh").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Build completed").assertIsDisplayed()
        composeRule.onNodeWithText("Panel footer").assertIsDisplayed()
        composeRule.onNodeWithText("Close").performClick()

        composeRule.runOnIdle {
            assertEquals(ActionId("panel.refresh"), dispatched)
            assertEquals(1, closed)
        }
    }

    @Test
    fun collapsedPanelKeepsHeaderAndToolbarButDoesNotComposeBodyOrFooter() {
        val refresh = actionNode("panel.refresh", "Refresh")
        var requestedExpansion: Boolean? = null

        composeRule.setContent {
            MaterialTheme {
                ActionPanelTemplate(
                    title = "Diagnostics",
                    actionSnapshot = snapshot(refresh),
                    onAction = {},
                    expanded = false,
                    onExpandedChange = { requestedExpansion = it },
                    footer = { Text("Hidden footer") },
                ) {
                    Text("Hidden body")
                }
            }
        }

        composeRule.onNodeWithText("Diagnostics").assertIsDisplayed()
        composeRule.onNodeWithText("Refresh").assertIsDisplayed()
        composeRule.onAllNodesWithText("Hidden body").assertCountEquals(0)
        composeRule.onAllNodesWithText("Hidden footer").assertCountEquals(0)
        composeRule.onNodeWithText("Expand").performClick()

        composeRule.runOnIdle { assertEquals(true, requestedExpansion) }
    }

    @Test
    fun nonToolbarActionsAreNotExposedInPanelHeader() {
        val refresh = actionNode("panel.refresh", "Refresh")
        val delete = ResolvedActionTreeNode.Action(
            id = ActionNodeId("panel.delete.node"),
            definition = ActionDefinition(
                id = ActionId("panel.delete"),
                providerId = ActionProviderId("panel.template.test"),
                title = "Delete",
                surfaces = setOf(ActionSurface.CONTEXT_MENU),
            ),
            state = ActionState(),
            order = 1,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionPanelTemplate(
                    title = "Panel",
                    actionSnapshot = snapshot(refresh, delete),
                    onAction = {},
                ) {
                    Text("Panel body")
                }
            }
        }

        composeRule.onNodeWithText("Refresh").assertIsDisplayed()
        composeRule.onAllNodesWithText("Delete").assertCountEquals(0)
    }

    private fun actionNode(id: String, title: String) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("panel.template.test"),
            title = title,
            surfaces = setOf(ActionSurface.TOOLBAR),
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("panel.template.test"),
        contextId = ActionContextId("panel.template.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
