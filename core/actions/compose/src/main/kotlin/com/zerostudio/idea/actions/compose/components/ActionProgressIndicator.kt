package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * Material 3 progress presentation for long-running Action work.
 *
 * A null [progress] represents indeterminate work. A non-null value is determinate and must be
 * finite within 0..1. This component only renders the supplied snapshot; task ownership,
 * cancellation and progress production remain outside the composition.
 */
@Composable
fun ActionProgressIndicator(
    progress: Float?,
    modifier: Modifier = Modifier,
    label: String? = null,
    supportingText: String? = null,
    showPercentage: Boolean = progress != null,
) {
    require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
        "Action progress must be finite and between 0 and 1"
    }
    require(label == null || label.isNotBlank()) { "Progress label cannot be blank" }
    require(supportingText == null || supportingText.isNotBlank()) {
        "Progress supporting text cannot be blank"
    }

    val percentage = progress?.let { (it * 100f).toInt() }
    val semanticDescription = label ?: "Action progress"
    val semanticState = percentage?.let { "$it percent" } ?: "In progress"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = semanticDescription
                stateDescription = semanticState
                if (progress != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
                }
            },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label != null || (showPercentage && percentage != null)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (label != null) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (showPercentage && percentage != null) {
                    Text(
                        text = String.format(Locale.ROOT, "%d%%", percentage),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = if (label == null) 0.dp else 12.dp),
                    )
                }
            }
        }

        if (progress == null) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        } else {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
