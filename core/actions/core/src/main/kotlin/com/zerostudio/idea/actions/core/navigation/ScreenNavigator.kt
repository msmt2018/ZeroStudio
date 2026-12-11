package com.zerostudio.idea.actions.core.navigation

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface NavigationResult {
  data class Navigated(val entry: ScreenEntry, val reused: Boolean) : NavigationResult
  data class Popped(val entry: ScreenEntry) : NavigationResult
  data class PoppedTo(val destinationId: DestinationId, val removedCount: Int) : NavigationResult
  data class Cleared(val removedCount: Int) : NavigationResult
  data class Restored(val snapshot: NavigationSnapshot) : NavigationResult
  data object EmptyBackStack : NavigationResult
  data class DestinationMissing(val destinationId: DestinationId) : NavigationResult
  data class HostUnavailable(
    val hostId: NavigationHostId,
    val destinationKind: DestinationKind,
  ) : NavigationResult
  data class InvalidArguments(val reason: String) : NavigationResult
  data class HostRejected(val reason: String) : NavigationResult
  data class RollbackFailed(val reason: String) : NavigationResult
  data class RestoreRejected(val reason: String) : NavigationResult
  data class BackStackLimitReached(val maximumEntries: Int) : NavigationResult
}

/**
 * Serialized back-stack coordinator. It commits stack mutations only after host operations succeed
 * and attempts to restore already-closed entries if a multi-entry pop is rejected.
 */
class ScreenNavigator(
  private val hostId: NavigationHostId,
  private val destinations: DestinationRegistry,
  private val hosts: NavigationHostRegistry,
  private val maxBackStackEntries: Int = 128,
) {
  init { require(maxBackStackEntries > 0) }
  private val mutex = Mutex()
  private val entrySequence = AtomicLong(0L)
  private val mutableSnapshot = MutableStateFlow(
    NavigationSnapshot(0L, hostId, emptyList())
  )
  private val entries = ArrayList<ScreenEntry>()

  val snapshots: StateFlow<NavigationSnapshot> = mutableSnapshot.asStateFlow()
  val currentEntry: ScreenEntry? get() = mutableSnapshot.value.current

  suspend fun navigate(request: NavigationRequest): NavigationResult = mutex.withLock {
    val definition = destinations.find(request.destinationId)
      ?: return@withLock NavigationResult.DestinationMissing(request.destinationId)
    val validationError = definition.validateArguments(request.arguments)
    if (validationError != null) return@withLock NavigationResult.InvalidArguments(validationError)
    val normalizedArguments = definition.withDefaults(request.arguments)
    val host = hosts.find(hostId, definition.kind)
      ?: return@withLock NavigationResult.HostUnavailable(hostId, definition.kind)

    if (definition.instancePolicy == DestinationInstancePolicy.SINGLE_INSTANCE) {
      val existingIndex = entries.indexOfLast { it.destination.id == definition.id }
      if (existingIndex >= 0) {
        val existing = entries[existingIndex]
        val closeResult = closeRange(existingIndex + 1)
        if (closeResult is CloseRangeResult.Failure) return@withLock closeResult.result
        val removedCount = (closeResult as CloseRangeResult.Success).closed.size
        if (removedCount > 0) {
          entries.subList(existingIndex + 1, entries.size).clear()
          publish()
        }
        return@withLock NavigationResult.Navigated(existing, reused = true)
      }
    }

    val top = entries.lastOrNull()
    if (request.launchMode == NavigationLaunchMode.SINGLE_TOP &&
      top?.destination?.id == definition.id
    ) {
      return@withLock NavigationResult.Navigated(top, reused = true)
    }

    val replaceTop = request.launchMode == NavigationLaunchMode.REPLACE_TOP && top != null
    if (!replaceTop && entries.size >= maxBackStackEntries) {
      return@withLock NavigationResult.BackStackLimitReached(maxBackStackEntries)
    }
    val previousHost = if (replaceTop) {
      hosts.find(top!!.hostId, top!!.destination.kind)
        ?: return@withLock NavigationResult.HostUnavailable(top!!.hostId, top!!.destination.kind)
    } else null

    if (replaceTop) {
      when (val close = previousHost!!.close(top!!)) {
        NavigationHostResult.Accepted -> Unit
        is NavigationHostResult.Rejected -> return@withLock NavigationResult.HostRejected(close.reason)
      }
    }

    val entry = ScreenEntry(
      id = nextEntryId(),
      destination = definition,
      hostId = hostId,
      arguments = normalizedArguments,
    )
    when (val opened = host.open(entry)) {
      NavigationHostResult.Accepted -> {
        if (replaceTop) entries.removeAt(entries.lastIndex)
        entries += entry
        publish()
        NavigationResult.Navigated(entry, reused = false)
      }
      is NavigationHostResult.Rejected -> {
        if (replaceTop) {
          when (val rollback = previousHost!!.open(top!!)) {
            NavigationHostResult.Accepted -> Unit
            is NavigationHostResult.Rejected ->
              return@withLock NavigationResult.RollbackFailed(
                "Opening the new destination failed ('${opened.reason}') and restoring the previous entry failed ('${rollback.reason}')"
              )
          }
        }
        NavigationResult.HostRejected(opened.reason)
      }
    }
  }

  suspend fun pop(): NavigationResult = mutex.withLock {
    val top = entries.lastOrNull() ?: return@withLock NavigationResult.EmptyBackStack
    val host = hosts.find(top.hostId, top.destination.kind)
      ?: return@withLock NavigationResult.HostUnavailable(top.hostId, top.destination.kind)
    when (val result = host.close(top)) {
      NavigationHostResult.Accepted -> {
        entries.removeAt(entries.lastIndex)
        publish()
        NavigationResult.Popped(top)
      }
      is NavigationHostResult.Rejected -> NavigationResult.HostRejected(result.reason)
    }
  }

  suspend fun popTo(destinationId: DestinationId, inclusive: Boolean = false): NavigationResult =
    mutex.withLock {
      val targetIndex = entries.indexOfLast { it.destination.id == destinationId }
      if (targetIndex < 0) return@withLock NavigationResult.DestinationMissing(destinationId)
      val firstRemoved = if (inclusive) targetIndex else targetIndex + 1
      if (firstRemoved >= entries.size) {
        return@withLock NavigationResult.PoppedTo(destinationId, 0)
      }
      when (val result = closeRange(firstRemoved)) {
        is CloseRangeResult.Failure -> result.result
        is CloseRangeResult.Success -> {
          entries.subList(firstRemoved, entries.size).clear()
          publish()
          NavigationResult.PoppedTo(destinationId, result.closed.size)
        }
      }
    }

  suspend fun clearBackStack(): NavigationResult = mutex.withLock {
    if (entries.isEmpty()) return@withLock NavigationResult.Cleared(0)
    when (val result = closeRange(0)) {
      is CloseRangeResult.Failure -> result.result
      is CloseRangeResult.Success -> {
        val count = result.closed.size
        entries.clear()
        publish()
        NavigationResult.Cleared(count)
      }
    }
  }

  suspend fun restore(saved: NavigationSnapshot): NavigationResult = mutex.withLock {
    if (saved.hostId != hostId) {
      return@withLock NavigationResult.RestoreRejected("Navigation snapshot belongs to another host")
    }
    if (saved.entries.size > maxBackStackEntries) {
      return@withLock NavigationResult.BackStackLimitReached(maxBackStackEntries)
    }
    if (saved.entries.map(ScreenEntry::id).distinct().size != saved.entries.size) {
      return@withLock NavigationResult.RestoreRejected("Navigation snapshot contains duplicate ScreenEntry IDs")
    }
    if (saved.entries.any { it.hostId != hostId }) {
      return@withLock NavigationResult.RestoreRejected("Navigation snapshot contains an entry from another host")
    }
    val singleInstanceIds = saved.entries
      .filter { it.destination.instancePolicy == DestinationInstancePolicy.SINGLE_INSTANCE }
      .map { it.destination.id }
    if (singleInstanceIds.distinct().size != singleInstanceIds.size) {
      return@withLock NavigationResult.RestoreRejected(
        "Navigation snapshot contains multiple instances of a SINGLE_INSTANCE destination"
      )
    }
    val restoredEntries = ArrayList<ScreenEntry>(saved.entries.size)
    for (savedEntry in saved.entries) {
      val definition = destinations.find(savedEntry.destination.id)
        ?: return@withLock NavigationResult.DestinationMissing(savedEntry.destination.id)
      if (definition.restorePolicy == DestinationRestorePolicy.NEVER) {
        return@withLock NavigationResult.RestoreRejected(
          "Destination '${definition.id}' does not permit state restoration"
        )
      }
      val validationError = definition.validateArguments(savedEntry.arguments)
      if (validationError != null) return@withLock NavigationResult.InvalidArguments(validationError)
      if (hosts.find(hostId, definition.kind) == null) {
        return@withLock NavigationResult.HostUnavailable(hostId, definition.kind)
      }
      restoredEntries += ScreenEntry(
        id = savedEntry.id,
        destination = definition,
        hostId = hostId,
        arguments = definition.withDefaults(savedEntry.arguments),
        createdAt = savedEntry.createdAt,
      )
    }

    val host = hosts.find(hostId)
    if (restoredEntries.isNotEmpty() || entries.isNotEmpty()) {
      if (host == null) {
        val affectedKind = restoredEntries.firstOrNull()?.destination?.kind
          ?: entries.first().destination.kind
        return@withLock NavigationResult.HostUnavailable(hostId, affectedKind)
      }
      val unsupportedKind = restoredEntries.firstOrNull {
        it.destination.kind !in host.supportedKinds
      }?.destination?.kind
      if (unsupportedKind != null) {
        return@withLock NavigationResult.HostUnavailable(hostId, unsupportedKind)
      }
      when (val result = host.restore(restoredEntries)) {
        NavigationHostResult.Accepted -> Unit
        is NavigationHostResult.Rejected -> return@withLock NavigationResult.HostRejected(result.reason)
      }
    }
    entries.clear()
    entries.addAll(restoredEntries)
    val entryPrefix = hostId.value + ".entry."
    val restoredSequence = restoredEntries.mapNotNull { entry ->
      entry.id.value.takeIf { it.startsWith(entryPrefix) }
        ?.removePrefix(entryPrefix)
        ?.toLongOrNull()
    }.maxOrNull() ?: 0L
    entrySequence.updateAndGet { current -> maxOf(current, restoredSequence) }
    publish()
    NavigationResult.Restored(mutableSnapshot.value)
  }

  private sealed interface CloseRangeResult {
    data class Success(val closed: List<ScreenEntry>) : CloseRangeResult
    data class Failure(val result: NavigationResult) : CloseRangeResult
  }

  /** Closes entries top-down and rolls them back bottom-up if any host rejects a close. */
  private suspend fun closeRange(firstIndex: Int): CloseRangeResult {
    val toClose = entries.subList(firstIndex, entries.size).asReversed().toList()
    val closed = ArrayList<ScreenEntry>(toClose.size)
    for (entry in toClose) {
      val host = hosts.find(entry.hostId, entry.destination.kind)
      if (host == null) {
        return rollbackClosed(
          closed,
          NavigationResult.HostUnavailable(entry.hostId, entry.destination.kind),
        )
      }
      when (val result = host.close(entry)) {
        NavigationHostResult.Accepted -> closed += entry
        is NavigationHostResult.Rejected ->
          return rollbackClosed(closed, NavigationResult.HostRejected(result.reason))
      }
    }
    return CloseRangeResult.Success(closed)
  }

  private suspend fun rollbackClosed(
    closed: List<ScreenEntry>,
    failure: NavigationResult,
  ): CloseRangeResult.Failure {
    for (entry in closed.asReversed()) {
      val host = hosts.find(entry.hostId, entry.destination.kind)
        ?: return CloseRangeResult.Failure(
          NavigationResult.RollbackFailed("Host disappeared while restoring '${entry.destination.id}'")
        )
      when (val result = host.open(entry)) {
        NavigationHostResult.Accepted -> Unit
        is NavigationHostResult.Rejected -> return CloseRangeResult.Failure(
          NavigationResult.RollbackFailed(
            "Back-stack rollback failed for '${entry.destination.id}': ${result.reason}"
          )
        )
      }
    }
    return CloseRangeResult.Failure(failure)
  }

  private fun nextEntryId(): ScreenEntryId {
    val next = entrySequence.updateAndGet { Math.incrementExact(it) }
    return ScreenEntryId(hostId.value + ".entry." + next)
  }

  private fun publish() {
    val version = Math.incrementExact(mutableSnapshot.value.version)
    mutableSnapshot.value = NavigationSnapshot(version, hostId, entries)
  }
}
