package com.zerostudio.idea.actions.compose.components

import androidx.compose.material3.Badge
import androidx.compose.material3.BadgeDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

enum class ActionBadgeStyle { LABEL, COUNT, DOT }

/**
 * Compact semantic badge for Action controls and navigation surfaces.
 *
 * The caller owns the meaning and lifecycle of the value. This renderer only formats it and maps
 * an optional feedback status to the shared semantic palette.
 */
@Composable
fun ActionBadge(
    modifier: Modifier = Modifier,
    style: ActionBadgeStyle = ActionBadgeStyle.LABEL,
    label: String? = null,
    count: Int? = null,
    maxCount: Int = 99,
    contentDescription: String? = null,
    status: ActionFeedbackStatus? = null,
    feedbackColors: ActionFeedbackColors? = null,
    countContentDescription: ((Int) -> String)? = null,
    dotContentDescription: String = "Notification",
) {
    require(maxCount >= 1) { "Badge maxCount must be positive" }
    require(dotContentDescription.isNotBlank()) { "Badge dot content description cannot be blank" }
    require(contentDescription == null || contentDescription.isNotBlank()) {
        "Badge content description cannot be blank"
    }

    val text = when (style) {
        ActionBadgeStyle.LABEL -> {
            require(!label.isNullOrBlank() && count == null) {
                "LABEL badges require a non-blank label and no count"
            }
            label
        }
        ActionBadgeStyle.COUNT -> {
            require(count != null && count >= 0 && label == null) {
                "COUNT badges require a non-negative count and no label"
            }
            if (count!! > maxCount) "$maxCount+" else count.toString()
        }
        ActionBadgeStyle.DOT -> {
            require(label == null && count == null && !contentDescription.isNullOrBlank()) {
                "DOT badges require an accessible contentDescription and no text value"
            }
            null
        }
    }

    val accessibleLabel = contentDescription ?: when (style) {
        ActionBadgeStyle.LABEL -> text!!
        ActionBadgeStyle.COUNT -> countContentDescription?.invoke(count!!) ?: count!!.toString() + " notifications"
        ActionBadgeStyle.DOT -> dotContentDescription
    }
    val palette = feedbackColors ?: actionFeedbackColors()
    val containerColor = status?.let(palette::containerColorFor) ?: BadgeDefaults.containerColor
    val contentColor = status?.let(palette::colorFor) ?: MaterialTheme.colorScheme.onError

    Badge(
        modifier = modifier.semantics {
            this.contentDescription = accessibleLabel
        },
        containerColor = containerColor,
        contentColor = contentColor,
    ) {
        text?.let { androidx.compose.material3.Text(it) }
    }
}
