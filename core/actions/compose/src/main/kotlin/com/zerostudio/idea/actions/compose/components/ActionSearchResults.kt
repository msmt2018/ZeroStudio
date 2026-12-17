package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.util.Collections

/** Immutable search result supplied by the query owner. */
data class ActionSearchResultItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val supportingText: String? = null,
    val breadcrumb: String? = null,
    val badgeLabel: String? = null,
    val enabled: Boolean = true,
) {
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(subtitle == null || subtitle.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(breadcrumb == null || breadcrumb.isNotBlank())
        require(badgeLabel == null || badgeLabel.isNotBlank())
    }
}

/** A stable, independently headed result group. */
class ActionSearchResultGroup(
    val id: String,
    val title: String,
    val supportingText: String? = null,
    results: List<ActionSearchResultItem>,
) {
    val results: List<ActionSearchResultItem> = Collections.unmodifiableList(results.toList())
    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(supportingText == null || supportingText.isNotBlank())
        require(results.map(ActionSearchResultItem::id).distinct().size == results.size) {
            "Search result IDs must be unique within a group"
        }
    }
}

/**
 * Virtualized Material 3 search surface.
 *
 * Query execution, debounce, revision generation, stale-result rejection, cancellation,
 * pagination and result ownership remain with the host. A revision change resets the visible
 * result-list position so a previous query cannot leave the user at an unrelated scroll offset.
 * This renderer never starts work and never retains a task, dispatcher or lifecycle owner.
 */
@Composable
fun ActionSearchResults(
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
    maxResults: Int = DEFAULT_MAX_RESULTS,
    hasMore: Boolean = false,
    isLoadingMore: Boolean = false,
    loadMoreLabel: String = "Load more",
    loadingMoreLabel: String = "Loading more",
    onLoadMore: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank() && queryLabel.isNotBlank() && clearLabel.isNotBlank())
    require(searchingLabel.isNotBlank() && cancelLabel.isNotBlank())
    require(initialMessage.isNotBlank() && emptyMessage.isNotBlank())
    require(retryLabel.isNotBlank() && loadMoreLabel.isNotBlank() && loadingMoreLabel.isNotBlank())
    require(queryRevision >= 0L) { "Search query revision cannot be negative" }
    require(maxResults in 1..MAX_RESULTS) { "maxResults must be between 1 and $MAX_RESULTS" }
    require(errorMessage == null || errorMessage.isNotBlank())
    require(resultCountLabel == null || resultCountLabel.isNotBlank())
    require(onRetry == null || errorMessage != null) {
        "A retry callback requires an error message"
    }
    require(!isSearching || errorMessage == null) {
        "A search cannot be loading and failed at the same time"
    }
    require(!isSearching || onCancelSearch != null) {
        "An active search must expose its host cancellation callback"
    }
    require(!hasMore || onLoadMore != null) {
        "hasMore requires a host pagination callback"
    }
    require(!isLoadingMore || hasMore) {
        "Loading more results requires hasMore"
    }
    require(!isLoadingMore || onLoadMore != null)
    require(groups.map(ActionSearchResultGroup::id).distinct().size == groups.size) {
        "Search result group IDs must be unique"
    }
    val allResultIds = groups.flatMap { group -> group.results.map(ActionSearchResultItem::id) }
    require(allResultIds.distinct().size == allResultIds.size) {
        "Search result IDs must be unique across all groups"
    }

    val visibleGroups = remember(groups, maxResults) {
        var remaining = maxResults
        groups.mapNotNull { group ->
            if (remaining == 0) return@mapNotNull null
            val visible = group.results.take(remaining)
            remaining -= visible.size
            if (visible.isEmpty()) null else ActionSearchResultGroup(group.id, group.title, group.supportingText, visible)
        }
    }
    val visibleCount = remember(visibleGroups) {
        visibleGroups.sumOf { it.results.size }
    }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        header?.invoke()
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(queryLabel) },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    TextButton(onClick = { onQueryChange("") }) { Text(clearLabel) }
                }
            },
        )
        if (resultCountLabel != null) {
            Text(
                resultCountLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when {
            isSearching -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(searchingLabel, style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f))
                    TextButton(onClick = onCancelSearch!!) { Text(cancelLabel) }
                }
                when (progressStyle) {
                    ActionProgressStyle.LINEAR -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    ActionProgressStyle.CIRCULAR,
                    ActionProgressStyle.RING,
                    ActionProgressStyle.DOTS -> ActionProgressIndicator(
                        progress = null,
                        style = progressStyle,
                        showPercentage = false,
                        indicatorSize = 24.dp,
                        strokeWidth = 2.dp,
                    )
                }
            }
            errorMessage != null -> {
                Text(errorMessage, color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium)
                if (onRetry != null) TextButton(onClick = onRetry) { Text(retryLabel) }
            }
            visibleCount == 0 -> {
                if (query.isBlank()) {
                    Text(initialMessage, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                } else if (emptyContent != null) {
                    emptyContent()
                } else {
                    Text(emptyMessage, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            else -> key(queryRevision) {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    visibleGroups.forEach { group ->
                        item(key = "search-group:${group.id}") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(group.title, style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.semantics { heading() })
                                group.supportingText?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        items(
                            items = group.results,
                            key = { result -> "search-result:${group.id}:${result.id}" },
                            contentType = { "search-result" },
                        ) { result ->
                            SearchResultRow(result = result, onClick = onResultClick)
                        }
                    }
                    if (hasMore) {
                        item(key = "search-results-load-more") {
                            TextButton(
                                onClick = onLoadMore!!,
                                enabled = !isLoadingMore,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (isLoadingMore) loadingMoreLabel else loadMoreLabel)
                            }
                        }
                    }
                }
            }
        }
        footer?.invoke()
    }
}

@Composable
private fun SearchResultRow(
    result: ActionSearchResultItem,
    onClick: (ActionSearchResultItem) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().then(
            if (result.enabled) Modifier.clickable(
                role = Role.Button,
                onClick = { onClick(result) },
            ) else Modifier,
        ),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                result.breadcrumb?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    result.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (result.enabled) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result.subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                result.supportingText?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            result.badgeLabel?.let {
                Badge(containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer) { Text(it) }
            }
        }
    }
}

private const val DEFAULT_MAX_RESULTS = 500
private const val MAX_RESULTS = 5_000
