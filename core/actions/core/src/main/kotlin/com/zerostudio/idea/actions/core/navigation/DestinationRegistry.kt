package com.zerostudio.idea.actions.core.navigation

import com.zerostudio.idea.actions.core.model.ActionProviderId
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean

enum class DestinationRegistrationMode { REJECT_DUPLICATE, REPLACE_EXISTING }

interface DestinationRegistration : AutoCloseable {
  val destinationId: DestinationId
  val providerId: ActionProviderId
  val isClosed: Boolean
  override fun close()
}

class DestinationRegistrySnapshot internal constructor(
  val version: Long,
  definitions: Map<DestinationId, DestinationDefinition>,
) {
  val definitions: Map<DestinationId, DestinationDefinition> =
    Collections.unmodifiableMap(LinkedHashMap(definitions))

  operator fun get(id: DestinationId): DestinationDefinition? = definitions[id]
}

/** Thread-safe copy-on-write destination registry with atomic provider registration. */
class DestinationRegistry : AutoCloseable {
  private data class Entry(
    val definition: DestinationDefinition,
    val token: Long,
  )

  private val lock = Any()
  private val entries = LinkedHashMap<DestinationId, Entry>()
  private var sequence = 0L
  private var closed = false
  @Volatile private var currentSnapshot = DestinationRegistrySnapshot(0L, emptyMap())

  fun snapshot(): DestinationRegistrySnapshot = currentSnapshot
  fun find(id: DestinationId): DestinationDefinition? = currentSnapshot[id]

  fun register(
    definition: DestinationDefinition,
    mode: DestinationRegistrationMode = DestinationRegistrationMode.REJECT_DUPLICATE,
  ): DestinationRegistration = registerAll(listOf(definition), mode).single()

  fun registerAll(
    definitions: Collection<DestinationDefinition>,
    mode: DestinationRegistrationMode = DestinationRegistrationMode.REJECT_DUPLICATE,
  ): List<DestinationRegistration> {
    val batch = definitions.toList()
    if (batch.isEmpty()) return emptyList()
    require(batch.map(DestinationDefinition::id).distinct().size == batch.size) {
      "A destination registration batch cannot contain duplicate IDs"
    }

    return synchronized(lock) {
      check(!closed) { "DestinationRegistry is closed" }
      batch.forEach { definition ->
        check(entries[definition.id] == null || mode == DestinationRegistrationMode.REPLACE_EXISTING) {
          "Destination '${definition.id}' is already registered"
        }
      }
      var nextSequence = sequence
      val staged = batch.map { definition ->
        nextSequence = Math.incrementExact(nextSequence)
        Entry(definition, nextSequence)
      }
      val nextVersion = Math.incrementExact(currentSnapshot.version)
      sequence = nextSequence
      staged.forEach { entries[it.definition.id] = it }
      publish(nextVersion)
      staged.map { entry ->
        Registration(
          entry.definition.id,
          entry.definition.providerId,
          entry.token,
          isOwned = { synchronized(lock) { entries[entry.definition.id]?.token == entry.token } },
          unregister = { unregisterIfOwned(entry.definition.id, entry.token) },
        )
      }
    }
  }

  fun unregister(id: DestinationId): Boolean = synchronized(lock) {
    check(!closed) { "DestinationRegistry is closed" }
    if (id !in entries) return@synchronized false
    val nextVersion = Math.incrementExact(currentSnapshot.version)
    entries.remove(id)
    publish(nextVersion)
    true
  }

  fun unregisterProvider(providerId: ActionProviderId): Int = synchronized(lock) {
    check(!closed) { "DestinationRegistry is closed" }
    val ids = entries.values
      .filter { it.definition.providerId == providerId }
      .map { it.definition.id }
    if (ids.isEmpty()) return@synchronized 0
    val nextVersion = Math.incrementExact(currentSnapshot.version)
    ids.forEach(entries::remove)
    publish(nextVersion)
    ids.size
  }

  override fun close() {
    synchronized(lock) {
      if (closed) return
      val nextVersion = Math.incrementExact(currentSnapshot.version)
      closed = true
      entries.clear()
      publish(nextVersion)
    }
  }

  private fun unregisterIfOwned(id: DestinationId, token: Long) {
    synchronized(lock) {
      if (closed || entries[id]?.token != token) return
      val nextVersion = Math.incrementExact(currentSnapshot.version)
      entries.remove(id)
      publish(nextVersion)
    }
  }

  private fun publish(version: Long) {
    currentSnapshot = DestinationRegistrySnapshot(
      version,
      entries.mapValues { it.value.definition },
    )
  }

  private class Registration(
    override val destinationId: DestinationId,
    override val providerId: ActionProviderId,
    private val token: Long,
    private val isOwned: () -> Boolean,
    private val unregister: () -> Unit,
  ) : DestinationRegistration {
    private val closed = AtomicBoolean(false)
    override val isClosed: Boolean get() = closed.get() || !isOwned()
    override fun close() {
      if (closed.compareAndSet(false, true)) unregister()
    }
  }
}
