package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionSearchResultGroup
import com.zerostudio.idea.actions.compose.components.ActionSearchResultItem
import com.zerostudio.idea.actions.compose.components.ActionSearchResults

/** Canonical view.search.results template; query execution and cancellation remain host-owned. */
@Composable
fun SearchResultsTemplate(
    title: String,
    query: String,
    onQueryChange: (String) -> Unit,
    groups: List<ActionSearchResultGroup>,
    onResultClick: (ActionSearchResultItem) -> Unit,
    modifier: Modifier = Modifier,
    queryRevision: Long = 0L,
    queryLabel: String = "Search",
    clearLabel: String = "Clear",
    searchingLabel: String = "Searching",
    cancelLabel: String = "Cancel",
    initialMessage: String = "Enter a search query",
    emptyMessage: String = "No results found",
    errorMessage: String? = null,
    retryLabel: String = "Retry",
    onRetry: (() -> Unit)? = null,
    isSearching: Boolean = false,
    onCancelSearch: (() -> Unit)? = null,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    resultCountLabel: String? = null,
    maxResults: Int = 500,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    loadMoreLabel: String = "Load more",
    loadingMoreLabel: String = "Loading more",
    onLoadMore: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    ActionSearchResults(
        title = title, query = query, onQueryChange = onQueryChange, groups = groups,
        onResultClick = onResultClick, modifier = modifier, queryRevision = queryRevision,
        queryLabel = queryLabel, clearLabel = clearLabel, searchingLabel = searchingLabel,
        cancelLabel = cancelLabel, initialMessage = initialMessage, emptyMessage = emptyMessage,
        errorMessage = errorMessage, retryLabel = retryLabel, onRetry = onRetry,
        isSearching = isSearching, onCancelSearch = onCancelSearch, progressStyle = progressStyle,
        resultCountLabel = resultCountLabel, maxResults = maxResults, hasMore = hasMore,
        isLoadingMore = isLoadingMore, loadMoreLabel = loadMoreLabel, loadingMoreLabel = loadingMoreLabel,
        onLoadMore = onLoadMore,
        header = header, footer = footer, emptyContent = emptyContent,
    )
}
