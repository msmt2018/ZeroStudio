package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionOverflowMenu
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

class ActionOverflowMenuTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun triggerControlsExpandedStateAndActionDismissesExactlyOnce() {
        var expanded by mutableStateOf(false)
        var dispatches = 0
        val node = action("editor.copy", "Copy", ActionSurface.OVERFLOW_MENU)
        composeRule.setContent {
            MaterialTheme {
                ActionOverflowMenu(
                    snapshot = snapshot(node),
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                    onAction = { dispatches++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("More actions").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(true, expanded) }
        composeRule.onNodeWithText("Copy").assertIsDisplayed().performClick()
        composeRule.runOnIdle {
            assertEquals(1, dispatches)
            assertEquals(false, expanded)
        }
    }

    @Test
    fun surfaceFilteringExcludesActionsNotDeclaredForOverflow() {
        val snapshot = snapshot(
            action("editor.copy", "Copy", ActionSurface.OVERFLOW_MENU),
            action("editor.select-all", "Select all", ActionSurface.TOOLBAR),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionOverflowMenu(
                    snapshot = snapshot,
                    expanded = true,
                    onExpandedChange = {},
                    onAction = {},
                )
            }
        }

        composeRule.onNodeWithText("Copy").assertIsDisplayed()
        composeRule.onNodeWithText("Select all").assertIsNotDisplayed()
    }

    @Test
    fun hostCanKeepOverflowOpenAfterMultiActionSelection() {
        var expanded by mutableStateOf(true)
        var dispatches = 0
        composeRule.setContent {
            MaterialTheme {
                ActionOverflowMenu(
                    snapshot = snapshot(action("editor.copy", "Copy", ActionSurface.OVERFLOW_MENU)),
                    expanded = expanded,
                    onExpandedChange = { expanded = it },
                    onAction = { dispatches++ },
                    dismissOnAction = false,
                )
            }
        }

        composeRule.onNodeWithText("Copy").performClick()
        composeRule.runOnIdle {
            assertEquals(1, dispatches)
            assertEquals(true, expanded)
        }
    }

    private fun action(id: String, title: String, surface: ActionSurface) =
        ResolvedActionTreeNode.Action(
            id = ActionNodeId("$id.node"),
            definition = ActionDefinition(
                id = ActionId(id),
                providerId = ActionProviderId("tests.overflow"),
                title = title,
                surfaces = setOf(surface),
            ),
            state = ActionState(),
            order = 0,
        )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("tests.overflow"),
        contextId = ActionContextId("tests.context"),
        contextRevision = ActionRevision(0L),
        registryVersion = 0L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
