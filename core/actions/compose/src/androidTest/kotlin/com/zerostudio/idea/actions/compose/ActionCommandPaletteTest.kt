package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.templates.menu.CommandPaletteTemplate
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

class ActionCommandPaletteTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun searchesTitleAndKeywordsWithoutShowingNonMatchingActions() {
        val copy = ActionDefinition(
            id = ActionId("editor.copy"),
            providerId = ActionProviderId("editor.core"),
            title = "Copy",
            keywords = listOf("clipboard", "duplicate"),
            surfaces = setOf(ActionSurface.COMMAND_PALETTE),
        )
        val paste = ActionDefinition(
            id = ActionId("editor.paste"),
            providerId = ActionProviderId("editor.core"),
            title = "Paste",
            keywords = listOf("clipboard", "insert"),
            surfaces = setOf(ActionSurface.COMMAND_PALETTE),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("editor.commands"),
            contextId = ActionContextId("test"),
            contextRevision = ActionRevision(1L),
            registryVersion = 1L,
            nodes = listOf(
                ResolvedActionTreeNode.Group(
                    id = ActionNodeId("clipboard.group"),
                    title = "Clipboard",
                    enabled = true,
                    children = listOf(
                        ResolvedActionTreeNode.Action(
                            id = ActionNodeId("copy.node"),
                            definition = copy,
                            state = ActionState(),
                            order = 0,
                        ),
                        ResolvedActionTreeNode.Action(
                            id = ActionNodeId("paste.node"),
                            definition = paste,
                            state = ActionState(),
                            order = 1,
                        ),
                    ),
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        var dispatchedAction: ActionId? = null
        composeRule.setContent {
            MaterialTheme {
                CommandPaletteTemplate(
                    snapshot = snapshot,
                    expanded = true,
                    onDismissRequest = {},
                    onAction = { dispatchedAction = it.definition.id },
                    shortcutLabel = { definition -> if (definition.id == paste.id) "Ctrl+V" else null },
                    searchLabel = "Find command",
                    clearLabel = "Reset query",
                    emptyMessage = "No commands match",
                )
            }
        }

        composeRule.onNodeWithText("Find command").assertExists()
        composeRule.onNode(hasSetTextAction()).performTextInput("clipboard paste")
        composeRule.onNodeWithText("Paste").assertExists()
        composeRule.onNodeWithText("Clipboard").assertExists()
        composeRule.onAllNodesWithText("Copy").assertCountEquals(0)
        composeRule.onNodeWithText("Ctrl+V").assertExists()
        composeRule.onNodeWithText("Reset query").performClick()
        composeRule.onNode(hasSetTextAction()).performTextInput("clipboard")
        composeRule.onNodeWithText("Copy").assertExists()
        composeRule.onNodeWithText("Paste").assertExists()
        composeRule.onNode(hasSetTextAction()).performKeyInput {
            keyDown(Key.DirectionDown)
            keyUp(Key.DirectionDown)
            keyDown(Key.Enter)
            keyUp(Key.Enter)
        }
        composeRule.runOnIdle { assertEquals(ActionId("editor.paste"), dispatchedAction) }
    }
}
