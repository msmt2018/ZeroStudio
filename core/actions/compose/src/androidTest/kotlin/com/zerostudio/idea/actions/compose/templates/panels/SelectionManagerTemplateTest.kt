package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.semantics.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.components.ActionSelectionGroup
import com.zerostudio.idea.actions.compose.components.ActionSelectionItem
import org.junit.Rule
import org.junit.Test

class SelectionManagerTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rendersGroupedSelectionAndPublishesSingleItemChanges() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    supportingText = "Choose files for the batch operation",
                    groups = listOf(
                        ActionSelectionGroup(
                            id = "source",
                            title = "Source files",
                            items = listOf(
                                ActionSelectionItem("a.kt", "A.kt", supportingText = "Kotlin source"),
                                ActionSelectionItem("b.kt", "B.kt"),
                            ),
                        ),
                    ),
                    selectedIds = emptySet(),
                    onSelectionChange = { nextSelection = it },
                    header = { androidx.compose.material3.Text("Header slot") },
                    footer = { androidx.compose.material3.Text("Footer slot") },
                )
            }
        }
        composeRule.onNodeWithText("Files").assertIsDisplayed()
        composeRule.onNodeWithText("Source files").assertIsDisplayed()
        composeRule.onNodeWithText("A.kt").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("Header slot").assertIsDisplayed()
        composeRule.onNodeWithText("Footer slot").assertIsDisplayed()
        composeRule.runOnIdle { assert(nextSelection == setOf("a.kt")) }
    }

    @Test
    fun selectVisiblePreservesOffProjectionSelectionAndSkipsDisabledItems() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    groups = listOf(
                        ActionSelectionGroup(
                            id = "visible",
                            title = "Visible",
                            items = listOf(
                                ActionSelectionItem("a", "Alpha"),
                                ActionSelectionItem("b", "Beta"),
                                ActionSelectionItem("blocked", "Blocked", enabled = false),
                            ),
                        ),
                    ),
                    selectedIds = setOf("filtered-out"),
                    onSelectionChange = { nextSelection = it },
                )
            }
        }
        composeRule.onNodeWithContentDescription("Select visible").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "0 selected"),
        )
        composeRule.onNodeWithText("Select visible").performClick()
        composeRule.runOnIdle {
            assert(nextSelection == setOf("filtered-out", "a", "b"))
        }
    }

    @Test
    fun maximumSelectionBlocksNewItemsButAllowsDeselectingCurrentItems() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    groups = listOf(
                        ActionSelectionGroup(
                            id = "files",
                            title = "Files",
                            items = listOf(
                                ActionSelectionItem("a", "Alpha"),
                                ActionSelectionItem("b", "Beta"),
                            ),
                        ),
                    ),
                    selectedIds = setOf("a"),
                    maxSelection = 1,
                    onSelectionChange = { nextSelection = it },
                )
            }
        }
        composeRule.onNodeWithText("Beta").performClick()
        composeRule.runOnIdle { assert(nextSelection == null) }
        composeRule.onNodeWithText("Alpha").performClick()
        composeRule.runOnIdle { assert(nextSelection == emptySet<String>()) }
    }

    @Test
    fun invertVisiblePreservesHiddenSelectionAndTogglesOnlySelectableRows() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    groups = listOf(
                        ActionSelectionGroup(
                            id = "files",
                            title = "Files",
                            items = listOf(
                                ActionSelectionItem("a", "Alpha"),
                                ActionSelectionItem("b", "Beta"),
                                ActionSelectionItem("blocked", "Blocked", selectable = false),
                            ),
                        ),
                    ),
                    selectedIds = setOf("a", "hidden"),
                    onSelectionChange = { nextSelection = it },
                )
            }
        }
        composeRule.onNodeWithText("Invert visible").performClick()
        composeRule.runOnIdle { assert(nextSelection == setOf("hidden", "b")) }
        composeRule.onNodeWithText("Blocked").assertIsDisplayed()
    }

    @Test
    fun disabledRowsRemainVisibleAndCannotEmitSelectionChanges() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    groups = listOf(
                        ActionSelectionGroup(
                            id = "files",
                            title = "Files",
                            items = listOf(ActionSelectionItem("blocked", "Blocked", enabled = false)),
                        ),
                    ),
                    selectedIds = emptySet(),
                    onSelectionChange = { nextSelection = it },
                    emptyLabel = "No selectable items",
                )
            }
        }
        composeRule.onNodeWithText("Blocked").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assert(nextSelection == null) }
    }

    @Test
    fun clearSelectionRemovesHiddenAndVisibleSelection() {
        var nextSelection: Set<String>? = null
        composeRule.setContent {
            MaterialTheme {
                SelectionManagerTemplate(
                    title = "Files",
                    groups = listOf(
                        ActionSelectionGroup("visible", "Visible", items = listOf(ActionSelectionItem("a", "Alpha"))),
                    ),
                    selectedIds = setOf("a", "hidden"),
                    onSelectionChange = { nextSelection = it },
                )
            }
        }
        composeRule.onNodeWithText("Clear selection").performClick()
        composeRule.runOnIdle { assert(nextSelection == emptySet<String>()) }
    }
}
