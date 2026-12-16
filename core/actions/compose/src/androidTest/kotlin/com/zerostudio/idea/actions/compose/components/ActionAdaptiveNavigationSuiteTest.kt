package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.junit4.createComposeRule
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

class ActionAdaptiveNavigationSuiteTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun adaptiveSuiteRendersHostSelectionAndDispatchesOtherDestination() {
        val home = action("home", "Home", checked = true)
        val settings = action("settings", "Settings")
        var dispatched: ActionId? = null

        composeRule.setContent {
            MaterialTheme {
                ActionAdaptiveNavigationSuite(
                    snapshot = snapshot(home, settings),
                    onAction = { dispatched = it.definition.id },
                    content = { Text("Adaptive content") },
                )
            }
        }

        composeRule.onNodeWithText("Adaptive content").assertExists()
        composeRule.onNodeWithText("Home").assertIsSelected()
        composeRule.onNodeWithText("Settings").performClick()
        composeRule.runOnIdle { assertEquals(ActionId("adaptive.settings"), dispatched) }
    }

    @Test
    fun adaptiveSuiteInheritsDisabledAncestorAndFiltersNonNavigationActions() {
        val home = action("home", "Home", checked = true)
        val disabled = ResolvedActionTreeNode.Group(
            id = ActionNodeId("disabled.group"),
            title = "Disabled",
            enabled = false,
            children = listOf(action("restricted", "Restricted")),
            order = 1,
        )
        val toolbar = action("toolbar", "Toolbar", surfaces = setOf(ActionSurface.TOOLBAR))
        var dispatched: ActionId? = null

        composeRule.setContent {
            MaterialTheme {
                ActionAdaptiveNavigationSuite(
                    snapshot = snapshot(home, disabled, toolbar),
                    onAction = { dispatched = it.definition.id },
                    content = { Text("Adaptive content") },
                )
            }
        }

        composeRule.onNodeWithText("Restricted").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(null, dispatched) }
        composeRule.onNodeWithText("Toolbar").assertDoesNotExist()
    }

    private fun action(
        id: String,
        title: String,
        surfaces: Set<ActionSurface> = setOf(ActionSurface.NAVIGATION),
        checked: Boolean = false,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId("adaptive.$id"),
            providerId = ActionProviderId("adaptive.navigation.test"),
            title = title,
            surfaces = surfaces,
        ),
        state = ActionState(checked = checked),
        order = 0,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("adaptive.navigation.test"),
        contextId = ActionContextId("adaptive.navigation.test"),
        contextRevision = ActionRevision(1L),
        registryVersion = 1L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
