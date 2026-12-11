package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionDropdownMenu
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionDropdownMenuTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun visibleEnabledActionInvokesCallbackAndDismissesExactlyOnce() {
        var invocations = 0
        var dismissals = 0
        val node = ResolvedActionTreeNode.Action(
            id = ActionNodeId("copy-node"),
            definition = ActionDefinition(
                id = ActionId("editor.copy"),
                providerId = ActionProviderId("editor.core"),
                title = "Copy",
                accessibilityLabel = "Copy selected text",
            ),
            state = ActionState(),
            order = 0,
        )
        val snapshot = snapshot(node)

        composeRule.setContent {
            MaterialTheme {
                ActionDropdownMenu(
                    snapshot = snapshot,
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { invocations++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Copy selected text").assertExists().assertIsEnabled()
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.runOnIdle {
            assertEquals(1, invocations)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun disabledActionDoesNotInvokeActionCallback() {
        var invocations = 0
        val node = ResolvedActionTreeNode.Action(
            id = ActionNodeId("paste-node"),
            definition = ActionDefinition(
                id = ActionId("editor.paste"),
                providerId = ActionProviderId("editor.core"),
                title = "Paste",
            ),
            state = ActionState(enabled = false, disabledReason = "Read-only editor"),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                ActionDropdownMenu(
                    snapshot = snapshot(node),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = { invocations++ },
                )
            }
        }

        composeRule.onNodeWithContentDescription("Paste")
            .assertExists()
            .assertIsNotEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Read-only editor"))
            .performClick()
        composeRule.runOnIdle { assertEquals(0, invocations) }
    }

    private fun snapshot(node: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("editor.context"),
        contextId = ActionContextId("editor-session"),
        contextRevision = ActionRevision(0),
        registryVersion = 0,
        nodes = listOf(node),
        failures = emptyList(),
    )
}
