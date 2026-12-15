package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.core.result.ActionMessage

/**
 * One immutable notification projection. The stable [id] is supplied by the host and is used
 * exclusively for dismiss intents and stable lazy-list item identity; ActionMessage remains
 * a domain result without UI-specific identity or timestamp fields.
 */
data class ActionNotificationEntry(
    val id: String,
    val message: ActionMessage,
    val title: String? = null,
    val unread: Boolean = false,
) {
    init {
        require(id.isNotBlank()) { "Notification id cannot be blank" }
        require(title == null || title.isNotBlank()) { "Notification title cannot be blank" }
    }
}

/** Visual density for the notification stack; it does not change severity or message semantics. */
enum class ActionNotificationCenterStyle {
    STACKED,
    COMPACT,
    BANNER,
    INLINE,
}

/**
 * Host-controlled Material 3 notification collection.
 *
 * The input order is preserved exactly; callers should supply newest-first or priority-first
 * ordering according to their product policy. This renderer does not sort, deduplicate, persist,
 * time out, mark notifications read, or remove entries. Dismiss and expand/collapse are explicit
 * host intents. The list is height-bounded and virtualized so expanding a large notification
 * history does not compose every entry at once.
 */
@Composable
fun ActionNotificationCenter(
    notifications: List<ActionNotificationEntry>,
    modifier: Modifier = Modifier,
    title: String? = null,
    emptyMessage: String = "No notifications",
    style: ActionNotificationCenterStyle = ActionNotificationCenterStyle.STACKED,
    expanded: Boolean = false,
    maxVisibleItems: Int = 4,
    maxHeight: Dp = 480.dp,
    showMoreLabel: (Int) -> String = { count -> "Show $count more" },
    showLessLabel: String = "Show less",
    dismissLabel: String = "Dismiss",
    feedbackColors: ActionFeedbackColors? = null,
    onDismiss: ((String) -> Unit)? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    actionContent: (@Composable (ActionNotificationEntry) -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
) {
    require(title == null || title.isNotBlank()) { "Notification center title cannot be blank" }
    require(emptyMessage.isNotBlank()) { "Notification center empty message cannot be blank" }
    require(showLessLabel.isNotBlank()) { "Notification center show-less label cannot be blank" }
    require(dismissLabel.isNotBlank()) { "Notification dismiss label cannot be blank" }
    require(maxVisibleItems in 1..100) { "maxVisibleItems must be within 1..100" }
    require(maxHeight.value.isFinite() && maxHeight > 0.dp) { "Notification center maxHeight must be finite and positive" }
    require(notifications.map(ActionNotificationEntry::id).distinct().size == notifications.size) {
        "Notification ids must be unique within a center snapshot"
    }

    val hasOverflow = notifications.size > maxVisibleItems
    require(!expanded || hasOverflow) {
        "Notification center cannot be expanded when all notifications fit in the visible limit"
    }
    require(!hasOverflow || onExpandedChange != null) {
        "A host expansion callback is required when notifications exceed maxVisibleItems"
    }

    val visible = if (expanded) notifications else notifications.take(maxVisibleItems)
    val unreadCount = notifications.count(ActionNotificationEntry::unread)
    val expansionLabel = when {
        !hasOverflow -> null
        expanded -> showLessLabel
        else -> showMoreLabel(notifications.size - visible.size)
    }
    require(expansionLabel == null || expansionLabel.isNotBlank()) {
        "Notification center expansion label cannot be blank"
    }

    LazyColumn(
        modifier = modifier.heightIn(max = maxHeight),
        verticalArrangement = Arrangement.spacedBy(style.itemSpacing()),
    ) {
        if (title != null || unreadCount > 0) {
            item(key = "notification-center-header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (title != null) {
                        Text(
                            text = title,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    if (unreadCount > 0) {
                        Badge(
                            modifier = Modifier.semantics {
                                contentDescription = "$unreadCount unread notifications"
                            },
                        ) {
                            Text(if (unreadCount > 99) "99+" else unreadCount.toString())
                        }
                    }
                }
            }
        }

        if (visible.isEmpty()) {
            item(key = "notification-center-empty") {
                emptyContent?.invoke() ?: Text(
                    text = emptyMessage,
                    modifier = Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            itemsIndexed(
                items = visible,
                key = { _, notification -> notification.id },
                contentType = { _, _ -> "notification-message" },
            ) { index, notification ->
                ActionMessageCard(
                    message = notification.message,
                    title = notification.title,
                    style = style.messageStyle(),
                    colors = feedbackColors,
                    dismissLabel = dismissLabel,
                    onDismiss = onDismiss?.let { dismiss -> { dismiss(notification.id) } },
                    actionContent = actionContent?.let { content -> { content(notification) } },
                )
                if (style == ActionNotificationCenterStyle.INLINE && index < visible.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }

        if (hasOverflow) {
            item(key = "notification-center-expansion") {
                TextButton(
                    onClick = { onExpandedChange?.invoke(!expanded) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(requireNotNull(expansionLabel))
                }
            }
        }
    }
}

private fun ActionNotificationCenterStyle.messageStyle(): ActionMessageStyle = when (this) {
    ActionNotificationCenterStyle.STACKED -> ActionMessageStyle.CARD
    ActionNotificationCenterStyle.COMPACT -> ActionMessageStyle.COMPACT
    ActionNotificationCenterStyle.BANNER -> ActionMessageStyle.BANNER
    ActionNotificationCenterStyle.INLINE -> ActionMessageStyle.INLINE
}

private fun ActionNotificationCenterStyle.itemSpacing() = when (this) {
    ActionNotificationCenterStyle.STACKED -> 12.dp
    ActionNotificationCenterStyle.COMPACT -> 6.dp
    ActionNotificationCenterStyle.BANNER -> 8.dp
    ActionNotificationCenterStyle.INLINE -> 0.dp
}
