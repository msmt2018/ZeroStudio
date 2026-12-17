package com.zerostudio.idea.actions.core.search

import com.zerostudio.idea.actions.core.model.ActionId
import java.util.Collections
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/** Immutable usage information for one command. */
data class ActionHistoryEntry(
  val actionId: ActionId,
  val invocationCount: Long,
  val lastUsedAtMillis: Long,
) {
  init {
    require(invocationCount > 0L)
    require(lastUsedAtMillis >= 0L)
  }
}

/** Point-in-time immutable history view consumed by the search/ranking layer. */
class ActionHistorySnapshot(
  entries: Collection<ActionHistoryEntry>,
  val revision: Long,
) {
  val entries: Map<ActionId, ActionHistoryEntry> = Collections.unmodifiableMap(
    entries.associateByTo(LinkedHashMap()) { it.actionId },
  )

  init { require(revision >= 0L) }

  operator fun get(actionId: ActionId): ActionHistoryEntry? = entries[actionId]

  companion object {
    val Empty = ActionHistorySnapshot(emptyList(), 0L)
  }
}

/**
 * Host-owned command usage history.
 *
 * Persist implementations outside Core (for example DataStore/Room); the in-memory implementation
 * is suitable for previews, tests and short-lived hosts. Every invocation entry point should
 * record successful dispatches, not merely palette selections.
 */
interface ActionHistory {
  fun record(actionId: ActionId, atMillis: Long? = null)
  fun snapshot(): ActionHistorySnapshot
  fun remove(actionId: ActionId): Boolean
  fun clear()
}

/** Thread-safe bounded history implementation with injectable wall clock. */
class InMemoryActionHistory(
  private val maximumEntries: Int = 2_000,
  private val clockMillis: () -> Long = System::currentTimeMillis,
) : ActionHistory {
  private val lock = ReentrantReadWriteLock()
  private val entries = LinkedHashMap<ActionId, ActionHistoryEntry>()
  private var revision = 0L

  init { require(maximumEntries > 0) }

  override fun record(actionId: ActionId, atMillis: Long?) = lock.write {
    val timestamp = atMillis ?: clockMillis()
    require(timestamp >= 0L) { "History timestamps cannot be negative" }
    val previous = entries[actionId]
    entries[actionId] = ActionHistoryEntry(
      actionId = actionId,
      invocationCount = (previous?.invocationCount ?: 0L) + 1L,
      lastUsedAtMillis = maxOf(previous?.lastUsedAtMillis ?: 0L, timestamp),
    )
    revision++
    trimLocked()
  }

  override fun snapshot(): ActionHistorySnapshot = lock.read {
    ActionHistorySnapshot(entries.values.toList(), revision)
  }

  override fun remove(actionId: ActionId): Boolean = lock.write {
    val removed = entries.remove(actionId) != null
    if (removed) revision++
    removed
  }

  override fun clear() = lock.write {
    if (entries.isNotEmpty()) {
      entries.clear()
      revision++
    }
  }

  private fun trimLocked() {
    while (entries.size > maximumEntries) {
      val leastRecent = entries.values.minWithOrNull(
        compareBy<ActionHistoryEntry> { it.lastUsedAtMillis }
          .thenBy { it.invocationCount },
      ) ?: return
      entries.remove(leastRecent.actionId)
    }
  }
}
