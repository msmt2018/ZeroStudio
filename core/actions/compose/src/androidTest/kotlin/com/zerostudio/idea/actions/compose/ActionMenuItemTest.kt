package com.zerostudio.idea.actions.compose

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionCheckboxMenuItem
import com.zerostudio.idea.actions.compose.components.ActionMenuItem
import com.zerostudio.idea.actions.compose.components.ActionRadioMenuItem
import com.zerostudio.idea.actions.compose.components.ActionSwitchMenuItem
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.theme.ActionTheme
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionMenuItemTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun checkboxMenuItemExposesTriStateSemanticsAndDispatchesOnce() {
        var dispatches = 0
        val node = action(
            id = "editor.toggle-wrap",
            title = "Word wrap",
            kind = ActionPresentationKind.CHECKBOX_MENU_ITEM,
            state = ActionState(checked = false, indeterminate = true),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionCheckboxMenuItem(node = node, onClick = { dispatches++ })
            }
        }

        composeRule.onNodeWithContentDescription("Word wrap")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Checkbox))
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ToggleableState,
                ToggleableState.Indeterminate,
            ))
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(1, dispatches) }
    }

    @Test
    fun radioMenuItemExposesSelectedStateAndDisabledReason() {
        val node = action(
            id = "editor.mode.insert",
            title = "Insert mode",
            kind = ActionPresentationKind.RADIO_MENU_ITEM,
            state = ActionState(checked = true, enabled = false, disabledReason = "Editor is locked"),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionRadioMenuItem(node = node, onClick = {})
            }
        }

        composeRule.onNodeWithContentDescription("Insert mode")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Editor is locked"))
            .assertIsNotEnabled()
    }

    @Test
    fun switchMenuItemExposesSwitchSemanticsAndDispatchesOnce() {
        var dispatches = 0
        val node = action(
            id = "editor.toggle-wrap",
            title = "Word wrap",
            kind = ActionPresentationKind.SWITCH_MENU_ITEM,
            state = ActionState(checked = true),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionSwitchMenuItem(node = node, onClick = { dispatches++ })
            }
        }

        composeRule.onNodeWithContentDescription("Word wrap")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
            .assert(SemanticsMatcher.expectValue(
                SemanticsProperties.ToggleableState,
                ToggleableState.On,
            ))
            .assertIsEnabled()
            .performClick()
        composeRule.runOnIdle { assertEquals(1, dispatches) }
    }

    @Test
    fun loadingMenuItemUsesThemeConfiguredProgressRenderer() {
        val node = action(
            id = "project.sync",
            title = "Synchronize project",
            kind = ActionPresentationKind.MENU_ITEM,
            state = ActionState(loading = true, progress = 0.35f, progressText = "Downloading dependencies"),
        )
        composeRule.setContent {
            MaterialTheme {
                ActionTheme(progressStyle = ActionProgressStyle.LINEAR) {
                    ActionMenuItem(node = node, onClick = {})
                }
            }
        }
        composeRule.onNodeWithText("Synchronize project").assertExists()
        composeRule.onNodeWithText("Downloading dependencies").assertExists()
        composeRule.onNodeWithText("35%").assertExists()
    }

    @Test
    fun genericMenuItemRendersStandardActionAndDispatchesOnce() {
        var dispatches = 0
        val node = action(
            id = "editor.copy",
            title = "Copy",
            kind = ActionPresentationKind.MENU_ITEM,
        )
        composeRule.setContent {
            MaterialTheme {
                ActionMenuItem(node = node, onClick = { dispatches++ })
            }
        }
        composeRule.onNodeWithText("Copy").performClick()
        composeRule.runOnIdle { assertEquals(1, dispatches) }
    }

    private fun action(
        id: String,
        title: String,
        kind: ActionPresentationKind,
        state: ActionState = ActionState(),
    ) = ResolvedActionTreeNode.Action(
        id = ActionNodeId("$id.node"),
        definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("tests.menu-item"),
            title = title,
            presentationKind = kind,
        ),
        state = state,
        order = 0,
    )
}
