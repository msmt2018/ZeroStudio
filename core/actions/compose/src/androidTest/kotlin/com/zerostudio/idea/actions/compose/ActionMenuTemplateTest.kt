package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.catalog.ActionTemplateId
import com.zerostudio.idea.actions.compose.templates.menu.ActionMenuTemplate
import com.zerostudio.idea.actions.compose.templates.menu.CheckboxMenu
import com.zerostudio.idea.actions.compose.templates.menu.CheckboxMenuSelectAllState
import com.zerostudio.idea.actions.compose.templates.menu.GroupedMenu
import com.zerostudio.idea.actions.compose.templates.menu.IconTextMenu
import com.zerostudio.idea.actions.compose.templates.menu.ShortcutDisplayPlatform
import com.zerostudio.idea.actions.compose.templates.menu.RadioMenu
import com.zerostudio.idea.actions.compose.templates.menu.NestedMenu
import com.zerostudio.idea.actions.compose.templates.menu.validateNestedMenuMaximumDepth
import com.zerostudio.idea.actions.compose.templates.menu.validateRadioMenu
import com.zerostudio.idea.actions.compose.templates.menu.StandardDropdownMenu
import com.zerostudio.idea.actions.compose.templates.menu.ActionMenuTemplateKind
import com.zerostudio.idea.actions.compose.templates.menu.validateActionMenuTemplate
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.shortcut.Shortcut
import com.zerostudio.idea.actions.core.shortcut.ShortcutKey
import com.zerostudio.idea.actions.core.shortcut.ShortcutModifier
import com.zerostudio.idea.actions.core.shortcut.ShortcutScope
import com.zerostudio.idea.actions.core.shortcut.ShortcutStroke
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ActionMenuTemplateTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun assertTextExists(text: String) {
        composeRule.onAllNodesWithText(text).assertCountEquals(1)
    }

    @Test
    fun canonicalDropdownTemplateIdsResolveWithoutAliases() {
        ActionMenuTemplateKind.entries.forEach { kind ->
            assertEquals(kind, ActionMenuTemplateKind.fromId(kind.templateId))
        }
        assertNull(ActionMenuTemplateKind.fromId(ActionTemplateId("menu.context.editor")))
        assertTrue(ActionMenuTemplateKind.CHECKBOX.dismissOnAction.not())
        assertTrue(ActionMenuTemplateKind.RADIO.dismissOnAction)
    }

    @Test
    fun checkboxTemplateUsesCheckableSemanticsAndRemainsOpenAfterDispatch() {
        var invocations = 0
        var dismissals = 0
        val node = actionNode(
            id = "settings.logs",
            title = "Show logs",
            presentation = ActionPresentationKind.CHECKBOX_MENU_ITEM,
            state = ActionState(checked = true),
        )

        composeRule.setContent {
            MaterialTheme {
                CheckboxMenu(
                    snapshot = snapshot(node),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { invocations++ },
                )
            }
        }

        assertTextExists("Show logs")

        composeRule.onNodeWithText("Show logs")
            .assertIsEnabled()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            .performClick()

        composeRule.runOnIdle {
            assertEquals(1, invocations)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun checkboxMenuSelectAllUsesTriStateAndDelegatesMutationToHost() {
        var selectAllInvocations = 0
        var dismissals = 0
        val node = actionNode(
            id = "settings.console",
            title = "Show console",
            presentation = ActionPresentationKind.CHECKBOX_MENU_ITEM,
        )

        composeRule.setContent {
            MaterialTheme {
                CheckboxMenu(
                    snapshot = snapshot(node),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = {},
                    selectAll = CheckboxMenuSelectAllState(
                        label = "Select all",
                        state = ToggleableState.Indeterminate,
                    ),
                    onSelectAll = { selectAllInvocations++ },
                )
            }
        }

        assertTextExists("Select all")

        composeRule.onNodeWithText("Select all")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ToggleableState,
                ToggleableState.Indeterminate,
            ))
            .performClick()

        composeRule.runOnIdle {
            assertEquals(1, selectAllInvocations)
            assertEquals(0, dismissals)
        }
    }

    @Test
    fun radioTemplateUsesRadioSemanticsAndDismissesAfterDispatch() {
        var invocations = 0
        var dismissals = 0
        val node = actionNode(
            id = "view.sort.name",
            title = "Sort by name",
            presentation = ActionPresentationKind.RADIO_MENU_ITEM,
            state = ActionState(checked = true),
        )

        composeRule.setContent {
            MaterialTheme {
                ActionMenuTemplate(
                    snapshot = snapshot(node),
                    kind = ActionMenuTemplateKind.RADIO,
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { invocations++ },
                )
            }
        }

        assertTextExists("Sort by name")

        composeRule.onNodeWithText("Sort by name")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .performClick()

        composeRule.runOnIdle {
            assertEquals(1, invocations)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun radioMenuEnforcesOneSelectionPerIndependentActionGroup() {
        var invocations = 0
        var dismissals = 0
        val nodes = listOf(
            groupedRadioAction("view.sort.name", "Sort by name", "view.sort.mode", checked = true, order = 0),
            groupedRadioAction("view.sort.date", "Sort by date", "view.sort.mode", checked = false, order = 1),
            groupedRadioAction("view.layout.list", "List layout", "view.layout.mode", checked = false, order = 2),
            groupedRadioAction("view.layout.grid", "Grid layout", "view.layout.mode", checked = true, order = 3),
        )

        composeRule.setContent {
            MaterialTheme {
                RadioMenu(
                    snapshot = snapshot(nodes),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { invocations++ },
                )
            }
        }

        assertTextExists("Sort by name")

        composeRule.onNodeWithText("Sort by name")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
        assertTextExists("List layout")
        composeRule.onNodeWithText("List layout")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, false))
        assertTextExists("Grid layout")
        composeRule.onNodeWithText("Grid layout")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .performClick()

        composeRule.runOnIdle {
            assertEquals(1, invocations)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun radioMenuRejectsMissingOrAmbiguousSelectionGroups() {
        val missingGroup = actionNode(
            id = "view.sort.name",
            title = "Sort by name",
            presentation = ActionPresentationKind.RADIO_MENU_ITEM,
            state = ActionState(checked = true),
        )
        assertThrows(IllegalArgumentException::class.java) {
            validateRadioMenu(snapshot(missingGroup))
        }

        val noSelection = groupedRadioAction(
            "view.sort.name", "Sort by name", "view.sort.mode", checked = false,
        )
        assertThrows(IllegalArgumentException::class.java) {
            validateRadioMenu(snapshot(noSelection))
        }

        val duplicateSelection = listOf(
            groupedRadioAction("view.sort.name", "Sort by name", "view.sort.mode", checked = true, order = 0),
            groupedRadioAction("view.sort.date", "Sort by date", "view.sort.mode", checked = true, order = 1),
        )
        assertThrows(IllegalArgumentException::class.java) {
            validateRadioMenu(snapshot(duplicateSelection))
        }
    }

    @Test
    fun nestedMenuNavigatesLevelsAndReturnsUsingBackRow() {
        var invocations = 0
        var dismissals = 0
        val leaf = actionNode(id = "file.rename", title = "Rename", order = 0)
        val inner = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("submenu.file.operations"),
            title = "Operations",
            enabled = true,
            children = listOf(leaf),
            order = 0,
        )
        val outer = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("submenu.file"),
            title = "File",
            enabled = true,
            children = listOf(inner),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                NestedMenu(
                    snapshot = snapshot(outer),
                    expanded = true,
                    onDismissRequest = { dismissals++ },
                    onAction = { invocations++ },
                    maximumDepth = 2,
                )
            }
        }

        assertTextExists("File")

        composeRule.onNodeWithText("File").performClick()
        assertTextExists("Operations")
        composeRule.onNodeWithText("Operations").performClick()
        assertTextExists("Back")
        composeRule.onNodeWithText("Back").performClick()
        assertTrue(composeRule.onAllNodesWithText("Rename").fetchSemanticsNodes().isEmpty())
        assertTextExists("Operations")
        composeRule.onNodeWithText("Operations").performClick()
        assertTextExists("Rename")
        composeRule.onNodeWithText("Rename").performClick()

        composeRule.runOnIdle {
            assertEquals(1, invocations)
            assertEquals(1, dismissals)
        }
    }

    @Test
    fun nestedMenuEnforcesMaximumDepthAndRejectsInvalidBounds() {
        val inner = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("submenu.deep"),
            title = "Deep",
            enabled = true,
            children = listOf(actionNode(id = "file.open", title = "Open")),
            order = 0,
        )
        val outer = ResolvedActionTreeNode.Submenu(
            id = ActionNodeId("submenu.root"),
            title = "Root",
            enabled = true,
            children = listOf(inner),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                NestedMenu(
                    snapshot = snapshot(outer),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = {},
                    maximumDepth = 1,
                )
            }
        }
        composeRule.onNodeWithText("Root").performClick()
        assertTextExists("Deep")
        composeRule.onNodeWithText("Deep").assertIsNotEnabled()
        assertThrows(IllegalArgumentException::class.java) {
            validateNestedMenuMaximumDepth(0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            validateNestedMenuMaximumDepth(9)
        }
    }

    @Test
    fun iconTextMenuRendersPriorityShortcutWithPlatformModifierOrder() {
        var invocations = 0
        val scope = ShortcutScope.application("zerostudio")
        val node = ResolvedActionTreeNode.Action(
            id = ActionNodeId("editor.open.node"),
            definition = ActionDefinition(
                id = ActionId("editor.open"),
                providerId = ActionProviderId("editor.core"),
                title = "Open",
                shortcuts = listOf(
                    Shortcut(
                        listOf(ShortcutStroke(ShortcutKey.O, listOf(ShortcutModifier.CTRL))),
                        scope,
                        priority = 1,
                    ),
                    Shortcut(
                        listOf(ShortcutStroke(ShortcutKey.P, listOf(
                            ShortcutModifier.SHIFT, ShortcutModifier.CTRL,
                        ))),
                        scope,
                        priority = 10,
                    ),
                ),
            ),
            state = ActionState(),
            order = 0,
        )

        composeRule.setContent {
            MaterialTheme {
                IconTextMenu(
                    snapshot = snapshot(node),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = { invocations++ },
                    platform = ShortcutDisplayPlatform.WINDOWS,
                )
            }
        }

        assertTextExists("Open")

        composeRule.onNodeWithText("Open")
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ContentDescription,
                listOf("Open, shortcut Ctrl+Shift+P"),
            ))
        assertTextExists("Ctrl+Shift+P")
        assertTrue(composeRule.onAllNodesWithText("Ctrl+O").fetchSemanticsNodes().isEmpty())
        composeRule.onNodeWithText("Open").performClick()
        composeRule.runOnIdle { assertEquals(1, invocations) }

        composeRule.setContent {
            MaterialTheme {
                IconTextMenu(
                    snapshot = snapshot(node),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = {},
                    platform = ShortcutDisplayPlatform.APPLE,
                )
            }
        }
        assertTextExists("⌘⇧P")
    }

    @Test
    fun checkboxTemplateRejectsNonCheckboxActionDefinitions() {
        val invalid = actionNode(
            id = "settings.open",
            title = "Open settings",
            presentation = ActionPresentationKind.MENU_ITEM,
        )

        assertThrows(IllegalArgumentException::class.java) {
            validateActionMenuTemplate(ActionMenuTemplateKind.CHECKBOX, snapshot(invalid))
        }
    }

    @Test
    fun dropdownTemplateDoesNotRenderActionsOutsideItsSurface() {
        val contextOnly = ResolvedActionTreeNode.Action(
            id = ActionNodeId("context.only.node"),
            definition = ActionDefinition(
                id = ActionId("context.only"),
                providerId = ActionProviderId("tests.actions"),
                title = "Context-only command",
                surfaces = setOf(ActionSurface.CONTEXT_MENU),
            ),
            state = ActionState(),
            order = 0,
        )
        composeRule.setContent {
            MaterialTheme {
                StandardDropdownMenu(
                    snapshot = snapshot(contextOnly),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = {},
                )
            }
        }

        assertTrue(composeRule.onAllNodesWithText("Context-only command").fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun hiddenActionsAndRedundantSeparatorsAreNotRendered() {
        val nodes = listOf(
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.leading"), 0),
            actionNode(
                id = "settings.hidden",
                title = "Hidden setting",
                state = ActionState(visible = false),
                order = 1,
            ),
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.first"), 2),
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.second"), 3),
            actionNode(id = "settings.visible", title = "Visible setting", order = 4),
            ResolvedActionTreeNode.Separator(ActionNodeId("separator.trailing"), 5),
        )
        composeRule.setContent {
            MaterialTheme {
                GroupedMenu(
                    snapshot = snapshot(nodes),
                    expanded = true,
                    onDismissRequest = {},
                    onAction = {},
                    header = { androidx.compose.material3.Text("Menu header") },
                    footer = { androidx.compose.material3.Text("Menu footer") },
                )
            }
        }

        assertTextExists("Menu header")
        assertTextExists("Visible setting")
        assertTrue(composeRule.onAllNodesWithText("Hidden setting").fetchSemanticsNodes().isEmpty())
        assertTextExists("Menu footer")
    }

    private fun actionNode(
        id: String,
        title: String,
        presentation: ActionPresentationKind = ActionPresentationKind.MENU_ITEM,
        state: ActionState = ActionState(),
        order: Int = 0,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("tests.actions"),
            title = title,
            presentationKind = presentation,
        ),
        state = state,
        order = order,
    )

    private fun groupedRadioAction(
        id: String,
        title: String,
        groupId: String,
        checked: Boolean,
        order: Int = 0,
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("tests.actions"),
            groupId = ActionGroupId(groupId),
            title = title,
            presentationKind = ActionPresentationKind.RADIO_MENU_ITEM,
        ),
        state = ActionState(checked = checked),
        order = order,
    )

    private fun snapshot(vararg nodes: ResolvedActionTreeNode) = snapshot(nodes.toList())

    private fun snapshot(nodes: List<ResolvedActionTreeNode>) = ActionTreeSnapshot(
        treeId = ActionTreeId("tests.menu"),
        contextId = ActionContextId("tests.context"),
        contextRevision = ActionRevision(0L),
        registryVersion = 0L,
        nodes = nodes,
        failures = emptyList(),
    )
}
