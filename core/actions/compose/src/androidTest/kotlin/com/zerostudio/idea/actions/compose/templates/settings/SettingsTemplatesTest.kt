package com.zerostudio.idea.actions.compose.templates.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionSettingsCategory
import com.zerostudio.idea.actions.compose.components.ActionSettingsCategoryLayout
import com.zerostudio.idea.actions.compose.components.ActionSettingsDetailSection
import com.zerostudio.idea.actions.compose.components.ActionSettingsEntry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsTemplatesTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun twoPaneCategoryDispatchesSelectionAndRendersVirtualizedEntries() {
        var selected: String? = null
        composeRule.setContent {
            MaterialTheme {
                SettingsCategoryTemplate(
                    categories = listOf(ActionSettingsCategory("editor", "Editor", "Editing preferences"),
                        ActionSettingsCategory("appearance", "Appearance", badge = "3")),
                    selectedCategoryId = "editor",
                    entries = listOf(ActionSettingsEntry("wrap", "Word wrap", "Wrap long lines", control = { Text("Enabled") }),
                        ActionSettingsEntry("indent", "Indent size", statusLabel = "4 spaces", onClick = {})),
                    onCategorySelected = { selected = it },
                )
            }
        }
        composeRule.onAllNodesWithText("Editor").assertCountEquals(2)
        composeRule.onNodeWithText("Appearance").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Word wrap").assertIsDisplayed()
        composeRule.onNodeWithText("Enabled").assertIsDisplayed()
        composeRule.onNodeWithText("Indent size").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals("appearance", selected) }
    }

    @Test fun singlePaneCategorySelectorEmitsHostIntentAndEmptyCopy() {
        var selected: String? = null
        composeRule.setContent {
            MaterialTheme {
                SettingsCategoryTemplate(
                    categories = listOf(ActionSettingsCategory("general", "General"),
                        ActionSettingsCategory("storage", "Storage", badge = "New")),
                    selectedCategoryId = "general", entries = emptyList(),
                    onCategorySelected = { selected = it }, layout = ActionSettingsCategoryLayout.SINGLE_PANE,
                    emptyEntriesLabel = "No preferences",
                )
            }
        }
        composeRule.onNodeWithText("Storage").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("No preferences").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals("storage", selected) }
    }

    @Test fun disabledCategoryDoesNotDispatch() {
        var selected: String? = null
        composeRule.setContent {
            MaterialTheme {
                SettingsCategoryTemplate(
                    categories = listOf(ActionSettingsCategory("general", "General"),
                        ActionSettingsCategory("advanced", "Advanced", enabled = false)),
                    selectedCategoryId = "general", entries = emptyList(),
                    onCategorySelected = { selected = it },
                )
            }
        }
        composeRule.onNodeWithText("Advanced").assertIsNotEnabled().performClick()
        composeRule.runOnIdle { assertEquals(null, selected) }
    }

    @Test fun detailTemplateComposesSectionsValidationAndSwitchSlot() {
        var checked = false
        composeRule.setContent {
            MaterialTheme {
                SettingsDetailTemplate(
                    title = "Editor settings", supportingText = "Configure editor behavior",
                    sections = listOf(
                        ActionSettingsDetailSection("display", "Display", "Visual preferences",
                            listOf(ActionSettingsEntry("minimap", "Minimap", "Show document overview",
                                validationMessage = "Unavailable in compact mode",
                                control = { enabled -> Switch(checked, onCheckedChange = { checked = it }, enabled = enabled) }))),
                        ActionSettingsDetailSection("editing", "Editing",
                            entries = listOf(ActionSettingsEntry("auto-indent", "Auto indent", statusLabel = "Recommended", onClick = {}))),
                    ),
                )
            }
        }
        composeRule.onNodeWithText("Editor settings").assertIsDisplayed()
        composeRule.onNodeWithText("Display").assertIsDisplayed()
        composeRule.onNodeWithText("Minimap").assertIsDisplayed()
        composeRule.onNodeWithText("Unavailable in compact mode").assertIsDisplayed()
        composeRule.onNodeWithText("Editing").assertIsDisplayed()
        composeRule.onNodeWithText("Auto indent").assertIsDisplayed()
    }

    @Test fun detailTemplateHandlesEmptyStateAndFooter() {
        composeRule.setContent {
            MaterialTheme {
                SettingsDetailTemplate("Advanced", emptyList(), emptySectionsLabel = "No advanced settings",
                    footer = { Text("Reset preferences") })
            }
        }
        composeRule.onNodeWithText("No advanced settings").assertIsDisplayed()
        composeRule.onNodeWithText("Reset preferences").assertIsDisplayed()
    }
}
