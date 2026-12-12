package com.zerostudio.idea.actions.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.catalog.ActionTemplateId
import com.zerostudio.idea.actions.compose.templates.menu.ContextMenuTemplate
import com.zerostudio.idea.actions.compose.templates.menu.ContextMenuTemplateKind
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
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test

class ActionContextMenuTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun assertTextExists(text: String) {
        composeRule.onAllNodesWithText(text).assertCountEquals(1)
    }

    @Test
    fun canonicalContextMenuKindsResolveWithoutAliases() {
        ContextMenuTemplateKind.entries.forEach { kind ->
            assertSame(kind, ContextMenuTemplateKind.fromId(kind.templateId))
        }
        assertNull(ContextMenuTemplateKind.fromId(ActionTemplateId("menu.dropdown.standard")))
        assertEquals(
            setOf(ActionSurface.CONTEXT_MENU, ActionSurface.FILE_TREE),
            ContextMenuTemplateKind.FILE_TREE.requiredSurfaces,
        )
    }

    @Test
    fun fileTreeTemplateFiltersActionsToTheTargetAndDispatchesExactlyOnce() {
        var dispatched = 0
        var dismissed = 0
        val snapshot = snapshot(
            action("file.rename", "Rename", ActionSurface.CONTEXT_MENU, ActionSurface.FILE_TREE),
            action("editor.copy", "Copy", ActionSurface.CONTEXT_MENU),
            action("tab.close", "Close tab", ActionSurface.CONTEXT_MENU, ActionSurface.TAB),
        )

        composeRule.setContent {
            MaterialTheme {
                ContextMenuTemplate(
                    snapshot = snapshot,
                    kind = ContextMenuTemplateKind.FILE_TREE,
                    expanded = true,
                    onDismissRequest = { dismissed++ },
                    onAction = { dispatched++ },
                    content = { Box { Text("File target") } },
                )
            }
        }

        assertTextExists("Rename")

        composeRule.onNodeWithText("Rename").performClick()
        assertTrue(composeRule.onAllNodesWithText("Copy").fetchSemanticsNodes().isEmpty())
        assertTrue(composeRule.onAllNodesWithText("Close tab").fetchSemanticsNodes().isEmpty())
        composeRule.runOnIdle {
            assertEquals(1, dispatched)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun editorContextMenuSupportsHostSlotsAndKeepsMenuOpenWhenRequested() {
        var dispatched = 0
        var dismissed = 0
        composeRule.setContent {
            MaterialTheme {
                ContextMenuTemplate(
                    snapshot = snapshot(action("editor.copy", "Copy", ActionSurface.CONTEXT_MENU)),
                    kind = ContextMenuTemplateKind.EDITOR,
                    expanded = true,
                    onDismissRequest = { dismissed++ },
                    onAction = { dispatched++ },
                    dismissOnAction = false,
                    header = { Text("Editor commands") },
                    footer = { Text("More editor commands") },
                    content = { Box { Text("Editor target") } },
                )
            }
        }

        assertTextExists("Editor commands")
        assertTextExists("More editor commands")
        assertTextExists("Copy")
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.runOnIdle {
            assertEquals(1, dispatched)
            assertEquals(0, dismissed)
        }
    }

    @Test
    fun tabTemplateFiltersActionsToTabSurface() {
        var dispatched = 0
        val snapshot = snapshot(
            action("tab.close", "Close tab", ActionSurface.CONTEXT_MENU, ActionSurface.TAB),
            action("file.rename", "Rename file", ActionSurface.CONTEXT_MENU, ActionSurface.FILE_TREE),
        )

        composeRule.setContent {
            MaterialTheme {
                ContextMenuTemplate(
                    snapshot = snapshot,
                    kind = ContextMenuTemplateKind.TAB,
                    expanded = true,
                    onDismissRequest = {},
                    onAction = { dispatched++ },
                    content = { Box { Text("Tab target") } },
                )
            }
        }

        assertTextExists("Close tab")

        composeRule.onNodeWithText("Close tab").performClick()
        assertTrue(composeRule.onAllNodesWithText("Rename file").fetchSemanticsNodes().isEmpty())
        composeRule.runOnIdle { assertEquals(1, dispatched) }
    }

    private fun action(id: String, title: String, vararg surfaces: ActionSurface) =
        ResolvedActionTreeNode.Action(
            id = ActionNodeId("$id.node"),
            definition = ActionDefinition(
                id = ActionId(id),
                providerId = ActionProviderId("tests.context-menu"),
                title = title,
                surfaces = surfaces.toSet(),
            ),
            state = ActionState(),
            order = 0,
        )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = ActionTreeSnapshot(
        treeId = ActionTreeId("tests.context-menu"),
        contextId = ActionContextId("tests.context"),
        contextRevision = ActionRevision(0L),
        registryVersion = 0L,
        nodes = nodes.toList(),
        failures = emptyList(),
    )
}
