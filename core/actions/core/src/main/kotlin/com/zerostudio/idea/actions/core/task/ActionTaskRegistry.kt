package com.zerostudio.idea.actions.core.task

import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.result.ActionCancellation
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Identity boundary for duplicate-invocation policies. */
internal data class ActionExecutionKey(
  val actionId: ActionId,
  val contextId: ActionContextId,
  val ownerId: String,
)

internal sealed interface ActionTaskAdmission {
  data class Start(val replaced: List<ActionTask>) : ActionTaskAdmission
  data class Join(val existing: ActionTask) : ActionTaskAdmission
  data class Drop(val existing: ActionTask) : ActionTaskAdmission
  data class Reject(val reason: String) : ActionTaskAdmission
}

/**
 * Thread-safe task index with bounded terminal history.
 *
 * The registry retains task handles (each with its own StateFlow) so callers can observe active
 * and recently completed work without the registry creating an unbounded coroutine collector
 * per task. Terminal history is evicted oldest-first when the configured capacity is exceeded.
 */
class ActionTaskRegistry(
  private val maxRetainedTasks: Int = 512,
  private val maxActiveTasks: Int = 256,
) {
  private val lock = Any()
  private val retained = LinkedHashMap<ActionTaskId, ActionTask>()
  private val active = LinkedHashMap<ActionExecutionKey, LinkedHashMap<ActionTaskId, ActionTask>>()
  private var activeTaskCount = 0
  private val mutableTasks = MutableStateFlow<List<ActionTask>>(emptyList())

  init {
    require(maxRetainedTasks > 0)
    require(maxActiveTasks > 0)
  }

  val activeCount: Int get() = synchronized(lock) { activeTaskCount }

  /** A stable list of retained task handles; collect each task's state for live status updates. */
  val tasks: StateFlow<List<ActionTask>> = mutableTasks.asStateFlow()

  fun find(taskId: ActionTaskId): ActionTask? = synchronized(lock) { retained[taskId] }

  /** Cancels all active tasks owned by a provider before its handlers are unloaded. */
  fun cancelProvider(
    providerId: ActionProviderId,
    reason: ActionCancellation = ActionCancellation.PROVIDER_UNREGISTERED,
  ): Int {
    val matching = synchronized(lock) {
      active.values.asSequence().flatMap { it.values.asSequence() }
        .filter { it.providerId == providerId }
        .toList()
    }
    matching.forEach { it.cancel(reason) }
    return matching.size
  }

  fun active(actionId: ActionId, contextId: ActionContextId, ownerId: String): List<ActionTask> =
    synchronized(lock) {
      Collections.unmodifiableList(
        active[ActionExecutionKey(actionId, contextId, ownerId)]?.values?.toList() ?: emptyList()
      )
    }

  internal fun admit(
    task: ActionTask,
    key: ActionExecutionKey,
    policy: ActionConcurrencyPolicy,
  ): ActionTaskAdmission = synchronized(lock) {
    check(!retained.containsKey(task.taskId)) {
      "Action task ID '${task.taskId}' has already been used"
    }
    val existing = active[key]?.values?.toList().orEmpty()
    when (policy) {
      ActionConcurrencyPolicy.DROP -> if (existing.isNotEmpty()) {
        return@synchronized ActionTaskAdmission.Drop(existing.first())
      }
      ActionConcurrencyPolicy.JOIN -> if (existing.isNotEmpty()) {
        return@synchronized ActionTaskAdmission.Join(existing.first())
      }
      ActionConcurrencyPolicy.REPLACE -> Unit
      ActionConcurrencyPolicy.PARALLEL, ActionConcurrencyPolicy.QUEUE -> Unit
    }

    val replaced = if (policy == ActionConcurrencyPolicy.REPLACE) existing else emptyList()
    val currentActiveCount = activeTaskCount - replaced.size
    if (currentActiveCount >= maxActiveTasks) {
      return@synchronized ActionTaskAdmission.Reject(
        "Action task capacity reached ($maxActiveTasks active tasks)"
      )
    }
    // Capacity rejection is side-effect free: do not retain an unstarted task or consume its ID.
    retained[task.taskId] = task
    if (replaced.isNotEmpty()) active.remove(key)
    active.getOrPut(key) { LinkedHashMap() }[task.taskId] = task
    activeTaskCount = currentActiveCount + 1
    trimHistory()
    publish()
    ActionTaskAdmission.Start(Collections.unmodifiableList(replaced))
  }

  internal fun finish(task: ActionTask, key: ActionExecutionKey) {
    synchronized(lock) {
      active[key]?.let { running ->
        if (running.remove(task.taskId) != null) {
          activeTaskCount--
          check(activeTaskCount >= 0) { "Active action task count cannot become negative" }
        }
        if (running.isEmpty()) active.remove(key)
      }
      trimHistory()
      publish()
    }
  }

  private fun trimHistory() {
    if (retained.size <= maxRetainedTasks) return
    val activeIds = active.values.asSequence().flatMap { it.keys.asSequence() }.toHashSet()
    val iterator = retained.entries.iterator()
    while (retained.size > maxRetainedTasks && iterator.hasNext()) {
      val entry = iterator.next()
      if (entry.key !in activeIds && entry.value.isCompleted) iterator.remove()
    }
  }

  private fun publish() {
    mutableTasks.value = Collections.unmodifiableList(retained.values.toList())
  }
}
