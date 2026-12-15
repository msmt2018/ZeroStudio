package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.templates.forms.DialogPickerTemplate
import com.zerostudio.idea.actions.compose.components.ActionDialogPickerMode
import com.zerostudio.idea.actions.compose.components.ActionDialogPickerOption
import com.zerostudio.idea.actions.compose.components.ActionRecentItem
import com.zerostudio.idea.actions.compose.components.ActionSplitOrientation
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalMaterial3Api::class)
class AdvancedActionSurfacesTest {
    @get:Rule val composeRule = createComposeRule()

    @Test fun toolWindowControlsAreHostOwnedAndCollapsedContentIsRemoved() {
        var expanded by mutableStateOf(true)
        var pinned by mutableStateOf(false)
        var closed = 0
        composeRule.setContent {
            MaterialTheme {
                ToolWindowTemplate(
                    title = "Build", expanded = expanded, onExpandedChange = { expanded = it },
                    pinned = pinned, onPinnedChange = { pinned = it }, onClose = { closed++ },
                ) { Text("Build output") }
            }
        }
        composeRule.onNodeWithText("Build output").assertIsDisplayed()
        composeRule.onNodeWithText("Pin").performClick()
        composeRule.onNodeWithText("Collapse").performClick()
        composeRule.runOnIdle { assertEquals(true, pinned); assertEquals(false, expanded) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("Build output").assertCountEquals(0)
        composeRule.onNodeWithText("Close").performClick()
        composeRule.runOnIdle { assertEquals(1, closed) }
    }

    @Test fun sideInspectorSharesControlledPaneContract() {
        var pinned = false
        composeRule.setContent {
            MaterialTheme {
                SideInspectorTemplate(title = "Properties", pinned = pinned, onPinnedChange = { pinned = it }) {
                    Text("Selection properties")
                }
            }
        }
        composeRule.onNodeWithText("Selection properties").assertIsDisplayed()
        composeRule.onNodeWithText("Pin").performClick()
        composeRule.runOnIdle { assertEquals(true, pinned) }
    }

    @Test fun dialogPickerEmitsSelectionAndConfirmIntents() {
        var selected = setOf("one")
        var confirmed = 0
        composeRule.setContent {
            MaterialTheme {
                DialogPickerTemplate(
                    title = "Choose target",
                    options = listOf(ActionDialogPickerOption("one", "One"), ActionDialogPickerOption("two", "Two")),
                    selectedIds = selected, onSelectionChange = { selected = it },
                    onConfirm = { confirmed++ }, onDismissRequest = {}, mode = ActionDialogPickerMode.SINGLE,
                )
            }
        }
        composeRule.onNodeWithText("Two").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertEquals(setOf("two"), selected) }
        composeRule.onNodeWithText("Select").performClick()
        composeRule.runOnIdle { assertEquals(1, confirmed) }
    }

    @Test fun splitPaneComposesBothPanesAndKeepsRatioControlled() {
        var ratio = 0.4f
        composeRule.setContent {
            MaterialTheme {
                SplitPaneTemplate(
                    ratio = ratio, onRatioChange = { ratio = it },
                    orientation = ActionSplitOrientation.HORIZONTAL,
                    first = { Text("Explorer pane") }, second = { Text("Editor pane") },
                )
            }
        }
        composeRule.onNodeWithText("Explorer pane").assertIsDisplayed()
        composeRule.onNodeWithText("Editor pane").assertIsDisplayed()
        composeRule.runOnIdle { assertEquals(0.4f, ratio) }
    }

    @Test fun recentItemsExposeOpenPinRemoveAndClearIntents() {
        var opened: String? = null
        var pinned: Boolean? = null
        var removed: String? = null
        var cleared = 0
        val entries = listOf(ActionRecentItem("file-a", "MainActivity.kt", "Files", "app/src"))
        composeRule.setContent {
            MaterialTheme {
                RecentItemsTemplate(
                    items = entries, onOpen = { opened = it.id },
                    onPinChange = { _, value -> pinned = value },
                    onRemove = { removed = it.id }, onClear = { cleared++ },
                )
            }
        }
        composeRule.onNodeWithText("MainActivity.kt").performClick()
        composeRule.onNodeWithText("Pin").performClick()
        composeRule.onNodeWithText("Remove").performClick()
        composeRule.onNodeWithText("Clear all").performClick()
        composeRule.runOnIdle {
            assertEquals("file-a", opened)
            assertEquals(true, pinned)
            assertEquals("file-a", removed)
            assertEquals(1, cleared)
        }
    }

    @Test fun bottomSheetTemplateRendersContentAndHeader() {
        composeRule.setContent {
            MaterialTheme {
                BottomSheetActionsTemplate(title = "File actions", onDismissRequest = {}) {
                    Text("Open with")
                }
            }
        }
        composeRule.onNodeWithText("File actions").assertIsDisplayed()
        composeRule.onNodeWithText("Open with").assertIsDisplayed()
    }
}
