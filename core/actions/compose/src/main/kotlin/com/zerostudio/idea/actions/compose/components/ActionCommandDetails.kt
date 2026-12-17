package com.zerostudio.idea.actions.compose.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.util.Collections

/** Immutable command detail row. Sensitive values are redacted unless explicitly revealed. */
data class ActionCommandDetailItem(
    val id: String,
    val label: String,
    val value: String,
    val supportingText: String? = null,
    val sensitive: Boolean = false,
) {
    init {
        require(id.isNotBlank() && label.isNotBlank()) {
            "Command detail item identity and label cannot be blank"
        }
        require(value.isNotBlank()) { "Command detail value cannot be blank" }
        require(supportingText == null || supportingText.isNotBlank())
    }

    fun displayValue(revealSensitive: Boolean): String =
        if (sensitive && !revealSensitive) REDACTED_VALUE else value

    private companion object {
        const val REDACTED_VALUE = "••••••••"
    }
}

/** Immutable section with defensive ownership and unique row identities. */
class ActionCommandDetailSection(
    val id: String,
    val title: String,
    items: Collection<ActionCommandDetailItem>,
) {
    val items: List<ActionCommandDetailItem> = Collections.unmodifiableList(items.toList())

    init {
        require(id.isNotBlank() && title.isNotBlank())
        require(this.items.map(ActionCommandDetailItem::id).distinct().size == this.items.size) {
            "Command detail item IDs must be unique within a section"
        }
    }
}

/**
 * Host-published execution presentation. The host remains authoritative for capability,
 * cancellation policy and task lifecycle. Progress is never interpreted as terminal success.
 */
data class ActionCommandExecutionPresentation(
    val status: ActionFeedbackStatus = ActionFeedbackStatus.IDLE,
    val progress: Float? = null,
    val progressText: String? = null,
    val statusLabel: String? = null,
    val canRun: Boolean = false,
    val canCancel: Boolean = false,
) {
    init {
        require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
            "Command progress must be finite and between 0 and 1"
        }
        require(progress == null || status == ActionFeedbackStatus.RUNNING) {
            "Determinate progress is valid only while the command is running"
        }
        require(progressText == null || progressText.isNotBlank())
        require(statusLabel == null || statusLabel.isNotBlank())
        require(!canRun || status != ActionFeedbackStatus.RUNNING &&
            status != ActionFeedbackStatus.QUEUED) {
            "A running or queued command cannot be run again"
        }
        require(!canCancel || status == ActionFeedbackStatus.RUNNING ||
            status == ActionFeedbackStatus.QUEUED) {
            "Only queued or running commands can expose cancellation"
        }
    }
}

/**
 * Validates the complete command-detail projection independently of Compose.
 * Item IDs are globally unique because LazyColumn keys share one namespace.
 */
internal fun validateActionCommandDetailSections(sections: List<ActionCommandDetailSection>) {
    require(sections.map(ActionCommandDetailSection::id).distinct().size == sections.size) {
        "Command detail section IDs must be unique"
    }
    val allItems = sections.flatMap(ActionCommandDetailSection::items)
    require(allItems.map(ActionCommandDetailItem::id).distinct().size == allItems.size) {
        "Command detail item IDs must be unique across sections"
    }
}

/**
 * Material 3 command detail surface.
 *
 * This component renders immutable command metadata and an explicit host-published execution
 * snapshot. It never resolves parameters, invokes an Action handler, creates a task, changes
 * execution state, or infers completion from progress. Run and Cancel are intents sent to the
 * host; the host must re-publish the resulting execution snapshot.
 */
@Composable
fun ActionCommandDetails(
    title: String,
    sections: List<ActionCommandDetailSection>,
    execution: ActionCommandExecutionPresentation,
    modifier: Modifier = Modifier,
    description: String? = null,
    emptyLabel: String = "No command details",
    runLabel: String = "Run",
    cancelLabel: String = "Cancel",
    revealSensitiveValues: Boolean = false,
    parametersEnabled: Boolean = execution.status != ActionFeedbackStatus.RUNNING &&
        execution.status != ActionFeedbackStatus.QUEUED,
    progressStyle: ActionProgressStyle = ActionProgressStyle.LINEAR,
    feedbackColors: ActionFeedbackColors? = null,
    onRun: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
    header: (@Composable () -> Unit)? = null,
    parametersContent: (@Composable (enabled: Boolean) -> Unit)? = null,
    emptyContent: (@Composable () -> Unit)? = null,
    loadingContent: (@Composable () -> Unit)? = null,
    errorContent: (@Composable () -> Unit)? = null,
    detailsContent: (@Composable () -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    require(title.isNotBlank())
    require(description == null || description.isNotBlank())
    require(emptyLabel.isNotBlank() && runLabel.isNotBlank() && cancelLabel.isNotBlank())
    validateActionCommandDetailSections(sections)
    require(!execution.canRun || onRun != null) {
        "A runnable command requires a host run callback"
    }
    require(!execution.canCancel || onCancel != null) {
        "A cancellable command requires a host cancel callback"
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            header?.invoke()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() },
                )
                description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth().semantics {
                    stateDescription = execution.statusLabel ?: execution.status.name
                },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionStatusIndicator(
                    status = execution.status,
                    label = execution.statusLabel,
                    colors = feedbackColors,
                )
                Spacer(Modifier.weight(1f))
                if (onCancel != null) {
                    OutlinedButton(
                        onClick = onCancel,
                        enabled = execution.canCancel,
                    ) {
                        Text(cancelLabel)
                    }
                }
                if (onRun != null) {
                    Button(
                        onClick = onRun,
                        enabled = execution.canRun,
                    ) {
                        Text(runLabel)
                    }
                }
            }

            if (execution.status == ActionFeedbackStatus.RUNNING) {
                if (loadingContent != null) {
                    loadingContent()
                } else {
                    ActionProgressIndicator(
                        progress = execution.progress,
                        label = execution.progressText,
                        supportingText = null,
                        style = progressStyle,
                        status = execution.status,
                        feedbackColors = feedbackColors,
                        showPercentage = true,
                    )
                }
            }
            if (execution.status == ActionFeedbackStatus.ERROR) errorContent?.invoke()

            parametersContent?.invoke(parametersEnabled)

            if (sections.isEmpty()) {
                if (emptyContent != null) {
                    emptyContent()
                } else {
                    Text(
                        emptyLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sections.forEach { section ->
                        item(
                            key = "command-section:" + section.id,
                            contentType = "command-section",
                        ) {
                            Text(
                                section.title,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.fillMaxWidth()
                                    .padding(top = 4.dp)
                                    .semantics { heading() },
                            )
                        }
                        items(
                            items = section.items,
                            key = { "command-detail:" + it.id },
                            contentType = { "command-detail-item" },
                        ) { item ->
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                SelectionContainer {
                                    Text(
                                        item.displayValue(revealSensitiveValues),
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                                item.supportingText?.let {
                                    Text(
                                        it,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            detailsContent?.invoke()
            footer?.invoke()
        }
    }
}
