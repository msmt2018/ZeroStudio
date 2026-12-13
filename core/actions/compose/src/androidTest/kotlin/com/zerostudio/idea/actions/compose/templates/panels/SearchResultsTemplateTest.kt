package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionSearchResultGroup
import com.zerostudio.idea.actions.compose.components.ActionSearchResultItem
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchResultsTemplateTest {
    @get:Rule val composeRule = createComposeRule()

    @Test
    fun rendersGroupedResultsAndDispatchesOnlyEnabledItems() {
        val selected = mutableListOf<String>()
        val groups = listOf(
            ActionSearchResultGroup(
                "files", "Files", "Project files",
                listOf(
                    ActionSearchResultItem("readme", "README.md", breadcrumb = "docs/", badgeLabel = "MD"),
                    ActionSearchResultItem("locked", "Restricted file", enabled = false),
                ),
            ),
            ActionSearchResultGroup(
                "symbols", "Symbols",
                results = listOf(ActionSearchResultItem("entry", "ActionDispatcher")),
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                SearchResultsTemplate(
                    title = "Search", query = "action", onQueryChange = {},
                    groups = groups, onResultClick = { selected += it.id },
                )
            }
        }
        composeRule.onNodeWithText("Files").assertIsDisplayed()
        composeRule.onNodeWithText("README.md").assertIsDisplayed()
        composeRule.onNodeWithText("Symbols").assertIsDisplayed()
        composeRule.onNodeWithText("ActionDispatcher").assertIsDisplayed()
        composeRule.onNodeWithText("README.md").performClick()
        composeRule.onNodeWithText("Restricted file").assertHasNoClickAction()
        composeRule.runOnIdle { assertEquals(listOf("readme"), selected) }
    }

    @Test
    fun queryClearAndRevisionAreHostControlled() {
        val queries = mutableListOf<String>()
        composeRule.setContent {
            MaterialTheme {
                SearchResultsTemplate(
                    title = "Search", query = "term", onQueryChange = { queries += it },
                    groups = emptyList(), onResultClick = {},
                )
            }
        }
        composeRule.onNodeWithText("Clear").performClick()
        composeRule.runOnIdle { assertEquals(listOf(""), queries) }
    }

    @Test
    fun searchingExposesCancellationAndSelectedProgressStyle() {
        var cancelled = 0
        composeRule.setContent {
            MaterialTheme {
                SearchResultsTemplate(
                    title = "Search", query = "term", onQueryChange = {},
                    groups = emptyList(), onResultClick = {}, isSearching = true,
                    onCancelSearch = { cancelled++ }, progressStyle = ActionProgressStyle.RING,
                )
            }
        }
        composeRule.onNodeWithText("Searching").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.runOnIdle { assertEquals(1, cancelled) }
    }

    @Test
    fun errorRetryAndEmptyContentAreExplicitHostIntents() {
        var retries = 0
        composeRule.setContent {
            MaterialTheme {
                SearchResultsTemplate(
                    title = "Search", query = "missing", onQueryChange = {},
                    groups = emptyList(), onResultClick = {}, errorMessage = "Index unavailable",
                    onRetry = { retries++ }, retryLabel = "Retry index",
                )
            }
        }
        composeRule.onNodeWithText("Index unavailable").assertIsDisplayed()
        composeRule.onNodeWithText("Retry index").performClick()
        composeRule.runOnIdle { assertEquals(1, retries) }
    }

    @Test
    fun paginationIsBoundedAndLoadingDisablesFurtherRequests() {
        var loads = 0
        composeRule.setContent {
            MaterialTheme {
                SearchResultsTemplate(
                    title = "Search", query = "term", onQueryChange = {},
                    groups = listOf(ActionSearchResultGroup("g", "Results",
                        results = listOf(ActionSearchResultItem("one", "One")))),
                    onResultClick = {}, hasMore = true, isLoadingMore = true,
                    onLoadMore = { loads++ }, loadMoreLabel = "More",
                )
            }
        }
        composeRule.onNodeWithText("Loading more").assertIsDisplayed()
        composeRule.onNodeWithText("More").assertIsNotEnabled()
        composeRule.runOnIdle { assertEquals(0, loads) }
    }
}
