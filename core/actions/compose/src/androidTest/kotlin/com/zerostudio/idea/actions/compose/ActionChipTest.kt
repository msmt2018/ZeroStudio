package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionChip
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionChipTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun filterChipDispatchesAndDoesNotMutateResolvedSelection() {
        var dispatches = 0
        val node = action(ActionState(checked = false))
        composeRule.setContent {
            MaterialTheme { ActionChip(node = node, onClick = { dispatches++ }) }
        }
        composeRule.onNodeWithText("Only modified").assertIsEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals(1, dispatches)
            assertEquals(false, node.state.checked)
        }
    }

    @Test
    fun disabledReasonKeepsChipDisabled() {
        val node = action(ActionState(enabled = false, disabledReason = "Index is unavailable"))
        composeRule.setContent {
            MaterialTheme { ActionChip(node = node, onClick = {}) }
        }
        composeRule.onNodeWithText("Only modified").assertIsNotEnabled()
    }

    private fun action(state: ActionState) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("filter.modified.node"),
        definition = ActionDefinition(
            id = ActionId("filter.modified"),
            providerId = ActionProviderId("tests.chip"),
            title = "Only modified",
            presentationKind = ActionPresentationKind.CHIP,
        ),
        state = state,
        order = 0,
    )
}
