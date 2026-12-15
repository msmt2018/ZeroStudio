package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import com.zerostudio.idea.actions.compose.components.ActionFilterFacet

class FilterPanelTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rendersControlledQueryFacetsCountAndSlots() {
        var applied = false
        var reset = false
        var facetSelected: Boolean? = null
        composeRule.setContent {
            MaterialTheme {
                FilterPanelTemplate(
                    title = "Filters", query = "Kotlin", onQueryChange = {},
                    facets = listOf(ActionFilterFacet("language", "Language", selected = false,
                        onSelectionChange = { facetSelected = it })),
                    resultCountLabel = "12 results", onApply = { applied = true }, onReset = { reset = true },
                    header = { androidx.compose.material3.Text("Header") },
                    footer = { androidx.compose.material3.Text("Footer") },
                )
            }
        }
        composeRule.onNodeWithText("Filters").assertIsDisplayed()
        composeRule.onNodeWithText("Kotlin").assertIsDisplayed()
        composeRule.onNodeWithText("Language").assertIsDisplayed().performClick()
        composeRule.onNodeWithText("12 results").assertIsDisplayed()
        composeRule.onNodeWithText("Apply").performClick()
        composeRule.onNodeWithText("Reset").performClick()
        composeRule.onNodeWithText("Header").assertIsDisplayed()
        composeRule.onNodeWithText("Footer").assertIsDisplayed()
        composeRule.runOnIdle {
            assert(facetSelected == true)
            assert(applied && reset)
        }
    }

    @Test
    fun disabledFacetDoesNotEmitSelectionIntent() {
        var calls = 0
        composeRule.setContent {
            MaterialTheme {
                FilterPanelTemplate(
                    title = "Filters", query = "", onQueryChange = {},
                    facets = listOf(ActionFilterFacet("blocked", "Blocked", enabled = false,
                        onSelectionChange = { calls++ })),
                    onApply = {},
                )
            }
        }
        composeRule.onNodeWithText("Blocked").assertIsDisplayed().performClick()
        composeRule.runOnIdle { assert(calls == 0) }
    }
}
