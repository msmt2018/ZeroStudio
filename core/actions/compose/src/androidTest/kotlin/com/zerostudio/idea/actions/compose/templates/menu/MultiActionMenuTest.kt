package com.zerostudio.idea.actions.compose.templates.menu

import androidx.compose.material3.MaterialTheme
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

class MultiActionMenuTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun keepOpenPolicyDispatchesMultipleIndependentActionsWithoutDismissal() {
        val first = actionNode("file.save", "Save")
        val second = actionNode("file.format", "Format")
        val overflowOnly = actionNode(
            id = "file.publish",
            title = "Publish",
            surfaces = setOf(ActionSurface.OVERFLOW_MENU),
        )
        val dispatched = mutableListOf<String>()
        var dismissals = 0

        composeRule.setContent {
            MaterialTheme {
                MultiActionMenu(
                    snapshot = snapshot(first, second, overflowOnly),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { dispatched += it.definition.id.value },
                )
            }
        }

        composeRule.onAllNodesWithText("Save").assertIsDisplayed().performClick()
        composeRule.onAllNodesWithText("Format").assertIsDisplayed().performClick()
        composeRule.onAllNodesWithText("Publish").assertCountEquals(0)

        composeRule.runOnIdle {
            assertEquals(listOf("file.save", "file.format"), dispatched)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun dismissAfterActionPolicyClosesAfterExactlyOneDispatch() {
        val save = actionNode("file.save", "Save")
        val dispatched = mutableListOf<String>()
        var dismissals = 0

        composeRule.setContent {
            MaterialTheme {
                MultiActionMenu(
                    snapshot = snapshot(save),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { dispatched += it.definition.id.value },
                    dismissPolicy = MultiActionMenuDismissPolicy.DISMISS_AFTER_ACTION,
                )
            }
        }

        composeRule.onAllNodesWithText("Save").assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertEquals(listOf("file.save"), dispatched)
            assertEquals(1, dismissals)
        }
    }

    private fun actionNode(
        id: String,
        title: String,
        surfaces: Set<ActionSurface> = setOf(ActionSurface.DROPDOWN_MENU),
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("multi.action.menu.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = ActionState(),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("multi.action.menu.test"),
        contextId = ActionContextId("multi.action.menu.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
