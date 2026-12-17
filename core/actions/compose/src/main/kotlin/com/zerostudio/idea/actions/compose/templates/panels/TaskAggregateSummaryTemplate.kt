package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.zerostudio.idea.actions.compose.components.ActionFeedbackColors
import com.zerostudio.idea.actions.compose.components.ActionProgressStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateStyle
import com.zerostudio.idea.actions.compose.components.ActionTaskAggregateSummary
import com.zerostudio.idea.actions.core.task.ActionTaskAggregate

/**
 * Canonical view.task.aggregate-summary template.
 *
 * The caller supplies a fresh immutable aggregate projection from its task owner or registry.
 * This template owns no task subscription, cancellation, persistence or execution lifecycle.
 */
@Composable
fun TaskAggregateSummaryTemplate(
    aggregate: ActionTaskAggregate,
    modifier: Modifier = Modifier,
    title: String = "Task summary",
    emptyLabel: String = "No tasks",
    style: ActionTaskAggregateStyle = ActionTaskAggregateStyle.CARD,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    showBreakdown: Boolean = true,
    showPercentage: Boolean = true,
) {
    ActionTaskAggregateSummary(
        aggregate = aggregate,
        modifier = modifier,
        title = title,
        emptyLabel = emptyLabel,
        style = style,
        progressStyle = progressStyle,
        feedbackColors = feedbackColors,
        showBreakdown = showBreakdown,
        showPercentage = showPercentage,
    )
}
