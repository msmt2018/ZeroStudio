package com.zerostudio.idea.actions.core.navigation

import java.time.Instant
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

@JvmInline
value class NavigationHostId private constructor(val value: String) {
  companion object {
    operator fun invoke(value: String): NavigationHostId {
      require(value.isNotBlank()) { "NavigationHostId cannot be blank" }
      return NavigationHostId(value)
    }
  }
  override fun toString(): String = value
}

@JvmInline
value class ScreenEntryId private constructor(val value: String) {
  companion object {
    operator fun invoke(value: String): ScreenEntryId {
      require(value.isNotBlank()) { "ScreenEntryId cannot be blank" }
      return ScreenEntryId(value)
    }
  }
  override fun toString(): String = value
}

class ScreenEntry(
  val id: ScreenEntryId,
  val destination: DestinationDefinition,
  val hostId: NavigationHostId,
  arguments: DestinationArguments,
  val createdAt: Instant = Instant.now(),
) {
  val arguments: DestinationArguments = DestinationArguments(arguments.values)

  override fun equals(other: Any?): Boolean =
    other is ScreenEntry && id == other.id && destination == other.destination &&
      hostId == other.hostId && arguments == other.arguments && createdAt == other.createdAt

  override fun hashCode(): Int = listOf(id, destination, hostId, arguments, createdAt).hashCode()
}

class NavigationSnapshot internal constructor(
  val version: Long,
  val hostId: NavigationHostId,
  entries: Collection<ScreenEntry>,
) {
  val entries: List<ScreenEntry> = Collections.unmodifiableList(entries.toList())
  val current: ScreenEntry? get() = entries.lastOrNull()

  init { require(version >= 0L) }
}

sealed interface NavigationHostResult {
  data object Accepted : NavigationHostResult
  data class Rejected(val reason: String) : NavigationHostResult {
    init { require(reason.isNotBlank()) }
  }
}

/**
 * Adapter boundary for Activity, Fragment, View, Compose Screen, Dialog, BottomSheet and external
 * destinations. Host implementations own their framework lifecycle and must not leak it into Core.
 *
 * open/close must leave host state unchanged when returning Rejected. restore must be atomic: it
 * either replaces the complete host stack or leaves the previous host state intact.
 */
interface NavigationHost {
  val id: NavigationHostId
  val supportedKinds: Set<DestinationKind>
  suspend fun open(entry: ScreenEntry): NavigationHostResult
  suspend fun close(entry: ScreenEntry): NavigationHostResult
  suspend fun restore(entries: List<ScreenEntry>): NavigationHostResult
}

interface NavigationHostRegistration : AutoCloseable {
  val hostId: NavigationHostId
  val isClosed: Boolean
  override fun close()
}

/** One host per host ID; the host may support several destination kinds. */
class NavigationHostRegistry : AutoCloseable {
  private data class Entry(
    val host: NavigationHost,
    val supportedKinds: Set<DestinationKind>,
    val token: Long,
  )

  private val lock = Any()
  private val entries = LinkedHashMap<NavigationHostId, Entry>()
  private var sequence = 0L
  private var closed = false

  fun register(host: NavigationHost): NavigationHostRegistration {
    val kinds = Collections.unmodifiableSet(host.supportedKinds.toSet())
    require(kinds.isNotEmpty()) { "Navigation host must support at least one destination kind" }
    return synchronized(lock) {
      check(!closed) { "NavigationHostRegistry is closed" }
      check(host.id !in entries) { "Navigation host '${host.id}' is already registered" }
      sequence = Math.incrementExact(sequence)
      val token = sequence
      entries[host.id] = Entry(host, kinds, token)
      Registration(
        host.id,
        isOwned = { synchronized(lock) { entries[host.id]?.token == token } },
        unregister = { unregisterIfOwned(host.id, token) },
      )
    }
  }

  fun find(hostId: NavigationHostId): NavigationHost? =
    synchronized(lock) { entries[hostId]?.host }

  fun find(hostId: NavigationHostId, kind: DestinationKind): NavigationHost? =
    synchronized(lock) {
      entries[hostId]?.takeIf { kind in it.supportedKinds }?.host
    }

  fun unregister(hostId: NavigationHostId): Boolean = synchronized(lock) {
    check(!closed) { "NavigationHostRegistry is closed" }
    entries.remove(hostId) != null
  }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      closed = true
      entries.clear()
    }
  }

  private fun unregisterIfOwned(hostId: NavigationHostId, token: Long) {
    synchronized(lock) {
      if (closed || entries[hostId]?.token != token) return
      entries.remove(hostId)
    }
  }

  private class Registration(
    override val hostId: NavigationHostId,
    private val isOwned: () -> Boolean,
    private val unregister: () -> Unit,
  ) : NavigationHostRegistration {
    private val closed = AtomicBoolean(false)
    override val isClosed: Boolean get() = closed.get() || !isOwned()
    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }
  }
}
