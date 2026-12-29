package com.zerostudio.idea.utils.executioncommand

import com.zerostudio.idea.terminal.runtime.api.RuntimeCommandRequest

/**
 * Sequential, fail-fast batch execution over the isolated Terminal Runtime.
 *
 * Each task carries a complete Runtime request. In particular, callers must
 * choose the Rootfs and backend explicitly; this class never guesses which
 * installed environment should receive a command.
 */
class RuntimeCommandBatchRunner(
    private val commandRunner: RuntimeCommandRunner,
) {
    data class Task(
        val label: String,
        val request: RuntimeCommandRequest,
    ) {
        init {
            require(label.isNotBlank())
        }
    }

    data class TaskResult(
        val task: Task,
        val execution: RuntimeCommandExecution,
    )

    data class Report(
        val completed: List<TaskResult>,
        val failed: TaskResult?,
    ) {
        val isSuccess: Boolean get() = failed == null
        val completedCount: Int get() = completed.size
    }

    /**
     * Executes tasks in declaration order and stops at the first unsuccessful
     * exit status. Coroutine cancellation is propagated after RuntimeCommandRunner
     * has requested process cancellation and drained its output collector.
     */
    suspend fun executeBatch(vararg tasks: Task): Report {
        val completed = ArrayList<TaskResult>(tasks.size)
        for (task in tasks) {
            val result = TaskResult(task, commandRunner.execute(task.request))
            if (!result.execution.isSuccess) {
                return Report(
                    completed = completed.toList(),
                    failed = result,
                )
            }
            completed += result
        }
        return Report(completed = completed.toList(), failed = null)
    }
}
