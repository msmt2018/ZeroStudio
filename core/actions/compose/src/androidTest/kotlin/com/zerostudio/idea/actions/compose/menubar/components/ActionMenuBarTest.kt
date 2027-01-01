package com.zerostudio.idea.actions.compose.menubar.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarAuxiliaryEntry
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionMenuBarTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun nestedSubmenusCascadeWithoutReplacingTheirParentMenu() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.file"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.file"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                ResolvedActionTreeNode.Submenu(
                    id = ActionNodeId("file.export"),
                    title = "Export",
                    enabled = true,
                    children = listOf(
                        ResolvedActionTreeNode.Submenu(
                            id = ActionNodeId("file.export.formats"),
                            title = "Formats",
                            enabled = true,
                            children = listOf(
                                ResolvedActionTreeNode.Header(
                                    id = ActionNodeId("file.export.formats.header"),
                                    title = "Deep menu content",
                                    order = 0,
                                ),
                            ),
                            order = 0,
                        ),
                    ),
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("File").performClick()
        composeRule.onNodeWithText("Export").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Formats").assertIsDisplayed().performClick()

        composeRule.onNodeWithText("Export").assertIsDisplayed()
        composeRule.onNodeWithText("Formats").assertIsDisplayed()
        composeRule.onNodeWithText("Deep menu content").assertDoesNotExist()
    }

    @Test
    fun rendersTextStatusTextFieldAndCustomComposeEntries() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("view"),
            title = "View",
            tree = ActionTreeDefinition(id = ActionTreeId("tests.menu.view"), children = emptyList()),
        )
        val input = mutableStateOf("")
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.view"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = emptyList(),
            failures = emptyList(),
        )
        composeRule.setContent {
            val entries = listOf(
                ActionMenuBarAuxiliaryEntry.Text(
                    nodeId = ActionNodeId("view.text"), text = "Display options", order = 10,
                ),
                ActionMenuBarAuxiliaryEntry.Status(
                    nodeId = ActionNodeId("view.status"), text = "Renderer ready",
                    tone = ActionMenuBarAuxiliaryEntry.Status.Tone.SUCCESS, order = 20,
                ),
                ActionMenuBarAuxiliaryEntry.TextField(
                    nodeId = ActionNodeId("view.filter"), value = input.value,
                    onValueChange = { input.value = it }, label = "Search", order = 30,
                ),
                ActionMenuBarAuxiliaryEntry.Custom(
                    nodeId = ActionNodeId("view.custom"),
                    content = { Text("Custom slot") },
                    order = 40,
                ),
            )
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu), snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(menu.id to entries), onAction = { _, _ -> },
                )
            }
        }
        composeRule.onNodeWithText("View").performClick()
        composeRule.onNodeWithText("Display options").assertIsDisplayed()
        composeRule.onNodeWithText("Renderer ready").assertIsDisplayed()
        composeRule.onNode(hasSetTextAction()).performTextInput("terminal")
        composeRule.onNodeWithText("Custom slot").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals("terminal", input.value) }
    }
    @Test
    fun arrowDownOpensFocusedRootMenu() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.file"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.file"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Header(
                    id = ActionNodeId("file.keyboard.header"),
                    title = "Keyboard opened",
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("file.keyboard.focus"),
                                content = {
                                    Box(Modifier.testTag("root-keyboard-first").focusable()) {
                                        Text("Root keyboard first")
                                    }
                                },
                                order = 1,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("File").performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeRule.onAllNodesWithText("Keyboard opened").assertCountEquals(0)
        composeRule.onNodeWithTag("root-keyboard-first").assertIsFocused()
    }

    @Test
    fun rightArrowOpensFocusedSubmenuWithoutReplacingParent() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.submenu"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.submenu"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                ResolvedActionTreeNode.Submenu(
                    id = ActionNodeId("file.keyboard.export"),
                    title = "Export",
                    enabled = true,
                    children = listOf(
                        ResolvedActionTreeNode.Header(
                            id = ActionNodeId("file.keyboard.export.header"),
                            title = "Export formats",
                            order = 0,
                        ),
                    ),
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("file.keyboard.export.first"),
                                parentPath = listOf(ActionNodeId("file.keyboard.export")),
                                content = {
                                    Box(Modifier.testTag("child-keyboard-first").focusable()) {
                                        Text("Child keyboard first")
                                    }
                                },
                                order = 1,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("File").performClick()
        composeRule.onNodeWithText("Export").performKeyInput {
            pressKey(Key.DirectionRight)
        }
        composeRule.onNodeWithText("Export").assertIsDisplayed()
        composeRule.onAllNodesWithText("Export formats").assertCountEquals(0)
        composeRule.onNodeWithTag("child-keyboard-first").assertIsFocused()
    }

    @Test
    fun arrowDownMovesFocusToNextEntryInRootPopup() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("view"),
            title = "View",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.vertical"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.vertical"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = emptyList(),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("view.first.focus"),
                                content = {
                                    Box(Modifier.testTag("first-focus-target").focusable()) {
                                        Text("First focus target")
                                    }
                                },
                                order = 0,
                            ),
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("view.second.focus"),
                                content = {
                                    Box(Modifier.testTag("second-focus-target").focusable()) {
                                        Text("Second focus target")
                                    }
                                },
                                order = 1,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("View").performClick()
        composeRule.onNodeWithTag("first-focus-target")
            .performSemanticsAction(SemanticsActions.RequestFocus) { action -> action.invoke() }
        composeRule.onNodeWithTag("first-focus-target").performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeRule.onNodeWithTag("second-focus-target").assertIsFocused()
    }

    @Test
    fun arrowUpMovesFocusToPreviousEntryInRootPopup() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("view"),
            title = "View",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.vertical.up"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.vertical.up"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = emptyList(),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("view.up.first"),
                                content = {
                                    Box(Modifier.testTag("up-first-focus").focusable()) {
                                        Text("Up first focus")
                                    }
                                },
                                order = 0,
                            ),
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("view.up.second"),
                                content = {
                                    Box(Modifier.testTag("up-second-focus").focusable()) {
                                        Text("Up second focus")
                                    }
                                },
                                order = 1,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("View").performClick()
        composeRule.onNodeWithTag("up-second-focus")
            .performSemanticsAction(SemanticsActions.RequestFocus) { action -> action.invoke() }
        composeRule.onNodeWithTag("up-second-focus").performKeyInput {
            pressKey(Key.DirectionUp)
        }
        composeRule.onNodeWithTag("up-first-focus").assertIsFocused()
    }

    @Test
    fun arrowDownMovesFocusToNextEntryInCascadingSubmenu() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.child.vertical"),
                children = emptyList(),
            ),
        )
        val submenuId = ActionNodeId("file.tools")
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.child.vertical"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                ResolvedActionTreeNode.Submenu(
                    id = submenuId,
                    title = "Tools",
                    enabled = true,
                    children = listOf(
                        ResolvedActionTreeNode.Header(
                            id = ActionNodeId("file.tools.header"),
                            title = "Tool entries",
                            order = 0,
                        ),
                    ),
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("file.tools.first.focus"),
                                parentPath = listOf(submenuId),
                                content = {
                                    Box(Modifier.testTag("child-first-focus").focusable()) {
                                        Text("Child first focus")
                                    }
                                },
                                order = 1,
                            ),
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("file.tools.second.focus"),
                                parentPath = listOf(submenuId),
                                content = {
                                    Box(Modifier.testTag("child-second-focus").focusable()) {
                                        Text("Child second focus")
                                    }
                                },
                                order = 2,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("File").performClick()
        composeRule.onNodeWithText("Tools").performClick()
        composeRule.onNodeWithTag("child-first-focus")
            .performSemanticsAction(SemanticsActions.RequestFocus) { action -> action.invoke() }
        composeRule.onNodeWithTag("child-first-focus").performKeyInput {
            pressKey(Key.DirectionDown)
        }
        composeRule.onNodeWithTag("child-second-focus").assertIsFocused()
    }

    @Test
    fun closingCascadingSubmenuRestoresFocusToItsTrigger() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("file"),
            title = "File",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.focus.restore"),
                children = emptyList(),
            ),
        )
        val submenuId = ActionNodeId("file.export")
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.focus.restore"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                ResolvedActionTreeNode.Submenu(
                    id = submenuId,
                    title = "Export",
                    enabled = true,
                    children = listOf(
                        ResolvedActionTreeNode.Header(
                            id = ActionNodeId("file.export.header"),
                            title = "Export options",
                            order = 0,
                        ),
                    ),
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("file.export.focusable"),
                                parentPath = listOf(submenuId),
                                content = {
                                    Box(Modifier.testTag("export-child-focus").focusable()) {
                                        Text("Export child focus")
                                    }
                                },
                                order = 1,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("File").performClick()
        composeRule.onNodeWithText("Export").performClick()
        composeRule.onNodeWithTag("export-child-focus").assertIsFocused()
        composeRule.onNodeWithTag("export-child-focus").performKeyInput {
            pressKey(Key.Escape)
        }
        composeRule.onNodeWithText("Export").assertIsFocused()
    }

    @Test
    fun closingRootPopupRestoresFocusToItsMenuBarTrigger() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("view"),
            title = "View",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.keyboard.root.focus.restore"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.keyboard.root.focus.restore"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = emptyList(),
            failures = emptyList(),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    auxiliaryEntries = mapOf(
                        menu.id to listOf(
                            ActionMenuBarAuxiliaryEntry.Custom(
                                nodeId = ActionNodeId("view.root.focusable"),
                                content = {
                                    Box(Modifier.testTag("root-popup-focus").focusable()) {
                                        Text("Root popup focus")
                                    }
                                },
                                order = 0,
                            ),
                        ),
                    ),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("View").performClick()
        composeRule.onNodeWithTag("root-popup-focus").assertIsFocused()
        composeRule.onNodeWithTag("root-popup-focus").performKeyInput {
            pressKey(Key.Escape)
        }
        composeRule.onNodeWithText("View").assertIsFocused()
    }

    @Test
    fun clickingTheActiveRootMenuClosesItsPopup() {
        val menu = ActionMenuBarMenuDefinition(
            id = ActionMenuBarMenuId("edit"),
            title = "Edit",
            tree = ActionTreeDefinition(
                id = ActionTreeId("tests.menu.edit"),
                children = emptyList(),
            ),
        )
        val snapshot = ActionTreeSnapshot(
            treeId = ActionTreeId("tests.menu.edit"),
            contextId = ActionContextId("tests.context"),
            contextRevision = ActionRevision(0L),
            registryVersion = 0L,
            nodes = listOf(
                ResolvedActionTreeNode.Header(
                    id = ActionNodeId("edit.header"),
                    title = "Edit actions",
                    order = 0,
                ),
            ),
            failures = emptyList(),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionMenuBar(
                    menus = listOf(menu),
                    snapshots = mapOf(menu to snapshot),
                    onAction = { _, _ -> },
                )
            }
        }

        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onAllNodesWithText("Edit actions").assertCountEquals(0)
        composeRule.onNodeWithText("Edit").performClick()
        composeRule.onNodeWithText("Edit actions").assertDoesNotExist()
    }
}
