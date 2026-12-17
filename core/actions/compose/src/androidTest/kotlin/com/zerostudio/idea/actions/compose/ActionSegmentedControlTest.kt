package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionSegmentedControl
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionSegmentedControlTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun singleChoiceSegmentDispatchesWithoutMutatingHostSelection() {
        var dispatched: String? = null
        val nodes = listOf(
            option("view.list", "List", checked = true, order = 0),
            option("view.grid", "Grid", checked = false, order = 1),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionSegmentedControl(actions = nodes, onAction = { dispatched = it.definition.id.value })
            }
        }

        composeRule.onNodeWithText("Grid").assertIsEnabled().performClick()
        composeRule.runOnIdle {
            assertEquals("view.grid", dispatched)
            assertEquals(true, nodes[0].state.checked)
            assertEquals(false, nodes[1].state.checked)
        }
    }

    @Test
    fun rejectsAmbiguousSelectionAndMixedGroups() {
        val noSelection = listOf(
            option("view.list", "List", checked = false, order = 0),
            option("view.grid", "Grid", checked = false, order = 1),
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            composeRule.setContent {
                MaterialTheme { ActionSegmentedControl(actions = noSelection, onAction = {}) }
            }
            composeRule.waitForIdle()
        }
        val single = listOf(
            option("view.only", "Only", checked = true, order = 0),
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            composeRule.setContent {
                MaterialTheme { ActionSegmentedControl(actions = single, onAction = {}) }
            }
            composeRule.waitForIdle()
        }
        val mixed = listOf(
            option("view.list", "List", checked = true, order = 0, group = "view.mode"),
            option("view.grid", "Grid", checked = false, order = 1, group = "view.layout"),
        )
        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            composeRule.setContent {
                MaterialTheme { ActionSegmentedControl(actions = mixed, onAction = {}) }
            }
            composeRule.waitForIdle()
        }
    }

    private fun option(
        id: String,
        title: String,
        checked: Boolean,
        order: Int,
        group: String = "view.mode",
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("tests.segmented"),
            groupId = ActionGroupId(group),
            title = title,
            order = order,
            presentationKind = ActionPresentationKind.SEGMENTED_ITEM,
        ),
        state = ActionState(checked = checked),
        order = order,
    )
}
