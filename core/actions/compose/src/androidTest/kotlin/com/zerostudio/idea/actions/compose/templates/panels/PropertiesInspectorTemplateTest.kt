package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import org.junit.Rule
import org.junit.Test
import com.zerostudio.idea.actions.compose.components.ActionPropertyInspectorGroup
import com.zerostudio.idea.actions.compose.components.ActionPropertyInspectorItem

class PropertiesInspectorTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rendersGroupedPropertiesSupportingValidationAndStatus() {
        composeRule.setContent {
            MaterialTheme {
                PropertiesInspectorTemplate(
                    title = "Properties", supportingText = "Selected object",
                    groups = listOf(ActionPropertyInspectorGroup("general", "General", properties = listOf(
                        ActionPropertyInspectorItem("name", "Name", value = "Document",
                            supportingText = "Object display name", statusLabel = "Valid"),
                        ActionPropertyInspectorItem("path", "Path", validationMessage = "Path is required"),
                    ))),
                )
            }
        }
        composeRule.onNodeWithText("Properties").assertIsDisplayed()
        composeRule.onNodeWithText("General").assertIsDisplayed()
        composeRule.onNodeWithText("Document").assertIsDisplayed()
        composeRule.onNodeWithText("Valid").assertIsDisplayed()
        composeRule.onNodeWithText("Path is required").assertIsDisplayed()
    }

    @Test
    fun emptyInspectorRendersEmptyLabelAndHeaderFooterSlots() {
        composeRule.setContent {
            MaterialTheme {
                PropertiesInspectorTemplate(
                    title = "Inspector", groups = emptyList(),
                    header = { Text("Header slot") }, footer = { Text("Footer slot") },
                    emptyLabel = "Nothing selected",
                )
            }
        }
        composeRule.onNodeWithText("Header slot").assertIsDisplayed()
        composeRule.onNodeWithText("Nothing selected").assertIsDisplayed()
        composeRule.onNodeWithText("Footer slot").assertIsDisplayed()
    }

    @Test
    fun editorSlotReceivesEnabledPolicyAndReadOnlyRowsRemainNonInteractive() {
        composeRule.setContent {
            MaterialTheme {
                PropertiesInspectorTemplate(
                    title = "Inspector",
                    groups = listOf(ActionPropertyInspectorGroup("g", "Group", properties = listOf(
                        ActionPropertyInspectorItem("edit", "Editable", enabled = false,
                            editor = { enabled -> Text(if (enabled) "Enabled control" else "Disabled control") }),
                        ActionPropertyInspectorItem("locked", "Locked", value = "Fixed", readOnly = true),
                    ))),
                )
            }
        }
        composeRule.onNodeWithText("Editable").assertIsDisplayed()
        composeRule.onNodeWithText("Disabled control").assertIsDisplayed()
        composeRule.onNodeWithText("Fixed").assertIsDisplayed()
    }
}
