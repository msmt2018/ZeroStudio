package com.zerostudio.idea.actions.compose.templates.menu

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

class FloatingSelectionToolbarTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun visibleToolbarRendersOnlySelectionActionsAndDispatchesOriginalNode() {
        val selectionAction = actionNode("copy", "Copy", setOf(ActionSurface.SELECTION_TOOLBAR))
        val toolbarOnly = actionNode("build", "Build", setOf(ActionSurface.TOOLBAR))
        var dispatched: String? = null

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(selectionAction, toolbarOnly),
                    visible = true,
                    onAction = { dispatched = it.definition.id.value },
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onAllNodesWithText("Editor content").assertIsDisplayed()
        composeRule.onAllNodesWithText("Copy").assertIsDisplayed().performClick()
        composeRule.onAllNodesWithText("Build").assertCountEquals(0)
        composeRule.runOnIdle { assertEquals("selection.copy", dispatched) }
    }

    @Test
    fun hiddenToolbarDoesNotComposeSelectionActions() {
        val copy = actionNode("copy", "Copy", setOf(ActionSurface.SELECTION_TOOLBAR))

        composeRule.setContent {
            MaterialTheme {
                FloatingSelectionToolbarTemplate(
                    snapshot = snapshot(copy),
                    visible = false,
                    onAction = {},
                ) {
                    Text("Editor content")
                }
            }
        }

        composeRule.onAllNodesWithText("Editor content").assertIsDisplayed()
        composeRule.onAllNodesWithText("Copy").assertCountEquals(0)
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface>,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("selection.$id.node"),
        definition = ActionDefinition(
            id = ActionId("selection.$id"),
            providerId = ActionProviderId("selection.toolbar.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("selection.toolbar.test"),
        contextId = ActionContextId("selection.toolbar.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
