package com.zerostudio.idea.actions.core.task

import java.util.Collections
import kotlin.math.roundToInt

/**
 * Immutable aggregate projection for a bounded set of Action task snapshots.
 *
 * Progress is work completion, not success: every terminal task contributes 100%, queued tasks
 * contribute 0%, and running tasks contribute their reported fraction. The aggregate is
 * indeterminate whenever at least one active task has not reported a determinate fraction.
 * A failed or cancelled task therefore contributes to completed work while remaining visible in
 * its independent status counters.
 */
data class ActionTaskAggregate(
    val totalCount: Int,
    val queuedCount: Int,
    val runningCount: Int,
    val succeededCount: Int,
    val partiallySucceededCount: Int,
    val failedCount: Int,
    val cancelledCount: Int,
    val progress: Float?,
) {
    val activeCount: Int get() = queuedCount + runningCount
    val terminalCount: Int get() = totalCount - activeCount
    val hasFailures: Boolean get() = failedCount > 0
    val hasPartialSuccess: Boolean get() = partiallySucceededCount > 0
    val isTerminal: Boolean get() = totalCount > 0 && activeCount == 0
    val completionPercent: Int? get() = progress?.let { (it * 100f).roundToInt().coerceIn(0, 100) }

    init {
        require(listOf(
            totalCount, queuedCount, runningCount, succeededCount,
            partiallySucceededCount, failedCount, cancelledCount,
        ).all { it >= 0 }) { "Task aggregate counts cannot be negative" }
        require(queuedCount + runningCount + succeededCount + partiallySucceededCount +
            failedCount + cancelledCount == totalCount) {
            "Task aggregate counts must add up to totalCount"
        }
        require(progress == null || (progress.isFinite() && progress in 0f..1f)) {
            "Aggregate progress must be finite and between 0 and 1"
        }
        require(totalCount != 0 || progress == null) {
            "An empty task aggregate cannot publish progress"
        }
        require(totalCount == 0 || activeCount != 0 || progress == 1f) {
            "A terminal task aggregate must report complete work progress"
        }
        require(activeCount == 0 || runningCount != 0 || progress == 0f) {
            "A queue containing only queued tasks must report zero progress"
        }
        require(totalCount == 0 || activeCount == 0 || progress != null || runningCount > 0) {
            "A non-empty aggregate with active work must either be determinate or running"
        }
    }

    companion object {
        val EMPTY = ActionTaskAggregate(
            totalCount = 0,
            queuedCount = 0,
            runningCount = 0,
            succeededCount = 0,
            partiallySucceededCount = 0,
            failedCount = 0,
            cancelledCount = 0,
            progress = null,
        )

        /**
         * Builds a deterministic aggregate. Duplicate task identities are rejected so callers
         * cannot accidentally double-count a task when combining owner or filter projections.
         */
        fun from(snapshots: Collection<ActionTaskSnapshot>): ActionTaskAggregate {
            if (snapshots.isEmpty()) return EMPTY
            val owned = Collections.unmodifiableList(snapshots.toList())
            require(owned.map(ActionTaskSnapshot::taskId).distinct().size == owned.size) {
                "Task aggregate cannot contain duplicate task IDs"
            }

            var queued = 0
            var running = 0
            var succeeded = 0
            var partial = 0
            var failed = 0
            var cancelled = 0
            var completedWork = 0.0

            owned.forEach { task ->
                when (task.status) {
                    ActionTaskStatus.QUEUED -> queued++
                    ActionTaskStatus.RUNNING -> {
                        running++
                        val fraction = task.progress ?: return@forEach
                        completedWork += fraction.toDouble()
                    }
                    ActionTaskStatus.SUCCEEDED -> {
                        succeeded++
                        completedWork += 1.0
                    }
                    ActionTaskStatus.PARTIALLY_SUCCEEDED -> {
                        partial++
                        completedWork += 1.0
                    }
                    ActionTaskStatus.FAILED -> {
                        failed++
                        completedWork += 1.0
                    }
                    ActionTaskStatus.CANCELLED -> {
                        cancelled++
                        completedWork += 1.0
                    }
                }
            }

            val determinate = running == 0 || owned.none {
                it.status == ActionTaskStatus.RUNNING && it.progress == null
            }
            val progress = if (determinate) {
                (completedWork / owned.size).toFloat().coerceIn(0f, 1f)
            } else {
                null
            }

            return ActionTaskAggregate(
                totalCount = owned.size,
                queuedCount = queued,
                runningCount = running,
                succeededCount = succeeded,
                partiallySucceededCount = partial,
                failedCount = failed,
                cancelledCount = cancelled,
                progress = progress,
            )
        }
    }
}
