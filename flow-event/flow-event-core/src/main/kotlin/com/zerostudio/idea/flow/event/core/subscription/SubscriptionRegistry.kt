package com.zerostudio.idea.flow.event.core.subscription

import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe, read-optimized index of active topic/scope subscriptions.
 *
 * Registration and removal rebuild an immutable routing snapshot under a short writer lock.
 * Dispatch reads that snapshot without locking or allocating, then walks the event scope's
 * ancestry and visits only buckets that can match. The cost of a lookup is O(scope depth +
 * matching registrations), independent of unrelated topics and sibling scopes.
 *
 * A dispatch observes one consistent snapshot: registrations added or removed while its callback
 * is running take effect on the next dispatch. Callbacks execute outside the writer lock and may
 * safely register or close subscriptions reentrantly.
 *
 * The registry owns only registration metadata and values. The caller owns the lifetime and
 * thread-safety of each registered value.
 */
public class SubscriptionRegistry<T : Any> {
  private val writerLock = Any()
  private val registrations = HashMap<Long, Registration<T>>()
  private val mutableTopics = HashMap<String, MutableMap<ScopeId, MutableBucket<T>>>()
  private val mutableTopologies = HashMap<String, MutableMap<ScopeId, MutableTopology>>()

  @Volatile
  private var routingSnapshot: Map<String, TopicSnapshot<T>> = emptyMap()

  private var nextRegistrationId: Long = 1L

  /** Number of registrations in the current routing snapshot. */
  public val size: Int
    get() = registrationsSnapshotSize

  @Volatile
  private var registrationsSnapshotSize: Int = 0

  /**
   * Registers [value] for [topicId] at [scope].
   *
   * [EventScopeMatcher.Mode.EXACT] isolates the exact scope. The descendant mode additionally
   * matches events emitted by any child scope. The returned handle is idempotent and can be
   * closed from any thread.
   */
  public fun register(
    topicId: String,
    scope: EventScope,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    value: T,
  ): SubscriptionRegistration {
    require(topicId.isNotBlank()) { "topicId must not be blank" }

    val id = synchronized(writerLock) {
      check(nextRegistrationId > 0L && nextRegistrationId < Long.MAX_VALUE) {
        "Subscription registration identity space exhausted"
      }
      val topology = scope.topologyEntries()
      val topicTopology = mutableTopologies[topicId]
      for (entry in topology) {
        val existing = topicTopology?.get(entry.id)?.topology
        require(existing == null || existing == entry) {
          "Conflicting scope topology for topic '$topicId' and scope '" +
            entry.id.value + "': registered=" + existing + ", requested=" + entry
        }
      }

      val registrationId = nextRegistrationId++
      val registration = Registration(registrationId, topicId, scope.id, mode, value, topology)
      registrations[registrationId] = registration

      val mutableTopicTopology = mutableTopologies.getOrPut(topicId) { HashMap() }
      for (entry in topology) {
        val existing = mutableTopicTopology[entry.id]
        if (existing == null) {
          mutableTopicTopology[entry.id] = MutableTopology(entry, referenceCount = 1)
        } else {
          existing.referenceCount++
        }
      }

      val topicBuckets = mutableTopics.getOrPut(topicId) { HashMap() }
      val bucket = topicBuckets.getOrPut(scope.id) { MutableBucket() }
      when (mode) {
        EventScopeMatcher.Mode.EXACT -> bucket.exact.add(registration)
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS -> bucket.descendants.add(registration)
      }

      publishSnapshot()
      registrationId
    }

    return SubscriptionRegistration {
      remove(id)
    }
  }

  /**
   * Registers an exact-scope value without asserting a synthetic scope topology.
   *
   * This is the legacy ScopeId-only path. A later typed EventScope registration may establish
   * the topology for the same ID without conflicting with an invented CUSTOM scope.
   */
  internal fun registerExact(
    topicId: String,
    scopeId: ScopeId,
    value: T,
  ): SubscriptionRegistration {
    require(topicId.isNotBlank()) { "topicId must not be blank" }
    val id = synchronized(writerLock) {
      check(nextRegistrationId > 0L && nextRegistrationId < Long.MAX_VALUE) {
        "Subscription registration identity space exhausted"
      }
      val registrationId = nextRegistrationId++
      val registration = Registration(
        registrationId,
        topicId,
        scopeId,
        EventScopeMatcher.Mode.EXACT,
        value,
        emptyList(),
      )
      registrations[registrationId] = registration
      val topicBuckets = mutableTopics.getOrPut(topicId) { HashMap() }
      topicBuckets.getOrPut(scopeId) { MutableBucket() }.exact.add(registration)
      publishSnapshot()
      registrationId
    }
    return SubscriptionRegistration { remove(id) }
  }

  /** Visits only the exact bucket for [scopeId], without constructing or validating a scope. */
  internal fun forEachExactMatching(
    topicId: String,
    scopeId: ScopeId,
    action: (T) -> Unit,
  ): Int {
    val bucket = routingSnapshot[topicId]?.buckets?.get(scopeId) ?: return 0
    var visited = 0
    for (registration in bucket.exact) {
      action(registration.value)
      visited++
    }
    return visited
  }

  /** Suspending counterpart of [forEachExactMatching] over one immutable routing snapshot. */
  internal suspend fun forEachExactMatchingSuspending(
    topicId: String,
    scopeId: ScopeId,
    action: suspend (T) -> Unit,
  ): Int {
    val bucket = routingSnapshot[topicId]?.buckets?.get(scopeId) ?: return 0
    var visited = 0
    for (registration in bucket.exact) {
      action(registration.value)
      visited++
    }
    return visited
  }

  /**
   * Retains typed scope topology independently from an exact bucket's value registration.
   *
   * The legacy ScopeId-only API can share an exact bucket with typed scoped APIs without
   * inventing a CUSTOM topology. A typed registration still establishes and reference-counts
   * its real ancestry while that partition is alive.
   */
  internal fun registerTopology(
    topicId: String,
    scope: EventScope,
  ): SubscriptionRegistration {
    require(topicId.isNotBlank()) { "topicId must not be blank" }
    val topology = scope.topologyEntries()
    synchronized(writerLock) {
      val topicTopology = mutableTopologies[topicId]
      for (entry in topology) {
        val existing = topicTopology?.get(entry.id)?.topology
        require(existing == null || existing == entry) {
          "Conflicting scope topology for topic '$topicId' and scope '${entry.id.value}': " +
            "registered=$existing, requested=$entry"
        }
      }
      val mutableTopicTopology = mutableTopologies.getOrPut(topicId) { HashMap() }
      for (entry in topology) {
        val existing = mutableTopicTopology[entry.id]
        if (existing == null) {
          mutableTopicTopology[entry.id] = MutableTopology(entry, referenceCount = 1)
        } else {
          existing.referenceCount++
        }
      }
      publishSnapshot()
    }
    return SubscriptionRegistration { releaseTopology(topicId, topology) }
  }

  /**
   * Validates an additional typed scope view against the topology lease already retained by a
   * live partition, without acquiring another lease or publishing a new routing snapshot.
   */
  internal fun validateScopeTopology(topicId: String, scope: EventScope) {
    require(topicId.isNotBlank()) { "topicId must not be blank" }
    val topology = scope.topologyEntries()
    synchronized(writerLock) {
      val topicTopology = mutableTopologies[topicId]
      for (entry in topology) {
        val existing = topicTopology?.get(entry.id)?.topology
        require(existing == null || existing == entry) {
          "Conflicting scope topology for topic '$topicId' and scope '${entry.id.value}': " +
            "registered=$existing, requested=$entry"
        }
      }
    }
  }

  private fun releaseTopology(topicId: String, topology: List<ScopeTopologyEntry>) {
    synchronized(writerLock) {
      val topicTopology = mutableTopologies[topicId] ?: return@synchronized
      for (entry in topology) {
        val retained = topicTopology[entry.id] ?: continue
        retained.referenceCount--
        check(retained.referenceCount >= 0) { "Scope topology reference count underflow" }
        if (retained.referenceCount == 0) topicTopology.remove(entry.id)
      }
      if (topicTopology.isEmpty()) mutableTopologies.remove(topicId)
      publishSnapshot()
    }
  }

  /**
   * Registers a group of subscriptions and publishes one routing snapshot for the whole group.
   *
   * All topic/scope topology constraints are validated before the registry is mutated. The
   * returned group is one lifecycle lease: closing it removes every registration and publishes
   * one replacement snapshot. This is intended for owners that activate a domain or plugin with
   * many subscriptions at once; individual [register] remains preferable for isolated changes.
   *
   * Dispatches already using an earlier immutable snapshot may still visit the group's values.
   * Dispatches that capture a snapshot after [close][SubscriptionRegistrationGroup.close] returns
   * will not visit them.
   */
  public fun registerAll(
    specifications: Collection<SubscriptionSpec<T>>,
  ): SubscriptionRegistrationGroup {
    if (specifications.isEmpty()) return SubscriptionRegistrationGroup(size = 0, unregister = {})

    val requested = ArrayList(specifications)
    val ids = synchronized(writerLock) {
      val prepared = ArrayList<PreparedRegistration<T>>(requested.size)
      val pendingTopologies =
        HashMap<String, MutableMap<ScopeId, ScopeTopologyEntry>>()

      // Validate the complete batch against both the current registry and other entries in this
      // batch before mutating any registration or topology reference count.
      for (specification in requested) {
        val topology = specification.scope.topologyEntries()
        val pending = pendingTopologies.getOrPut(specification.topicId) { HashMap() }
        for (entry in topology) {
          val existing =
            pending[entry.id] ?: mutableTopologies[specification.topicId]?.get(entry.id)?.topology
          require(existing == null || existing == entry) {
            "Conflicting scope topology for topic '${specification.topicId}' and scope '" +
              entry.id.value + "': registered=" + existing + ", requested=" + entry
          }
          pending[entry.id] = entry
        }
        prepared += PreparedRegistration(specification, topology)
      }

      val registrationCount = prepared.size.toLong()
      check(
        nextRegistrationId > 0L &&
          registrationCount <= Long.MAX_VALUE - nextRegistrationId,
      ) {
        "Subscription registration identity space exhausted"
      }

      val registeredIds = ArrayList<Long>(prepared.size)
      for (entry in prepared) {
        val specification = entry.specification
        val registrationId = nextRegistrationId++
        val registration = Registration(
          registrationId,
          specification.topicId,
          specification.scope.id,
          specification.mode,
          specification.value,
          entry.topology,
        )
        registrations[registrationId] = registration
        registeredIds += registrationId

        val topicTopology = mutableTopologies.getOrPut(specification.topicId) { HashMap() }
        for (topologyEntry in entry.topology) {
          val existing = topicTopology[topologyEntry.id]
          if (existing == null) {
            topicTopology[topologyEntry.id] = MutableTopology(topologyEntry, referenceCount = 1)
          } else {
            existing.referenceCount++
          }
        }

        val topicBuckets = mutableTopics.getOrPut(specification.topicId) { HashMap() }
        val bucket = topicBuckets.getOrPut(specification.scope.id) { MutableBucket() }
        when (specification.mode) {
          EventScopeMatcher.Mode.EXACT -> bucket.exact.add(registration)
          EventScopeMatcher.Mode.SELF_AND_DESCENDANTS -> bucket.descendants.add(registration)
        }
      }

      publishSnapshot()
      registeredIds
    }

    return SubscriptionRegistrationGroup(ids.size) {
      removeAll(ids)
    }
  }

  /**
   * Visits registrations matching [eventScope] in nearest-scope-first order.
   *
   * Exact registrations are considered only at the event's own scope. Descendant registrations
   * are considered at the event scope and every ancestor. No temporary collections or locks are
   * used on the dispatch path. [action] may safely mutate this registry.
   *
   * @return the number of values visited.
   */
  public fun forEachMatching(
    topicId: String,
    eventScope: EventScope,
    action: (T) -> Unit,
  ): Int {
    val topicSnapshot = routingSnapshot[topicId] ?: return 0
    validateTopology(topicId, topicSnapshot.topologies, eventScope)
    val bucketsByScope = topicSnapshot.buckets
    var visited = 0
    var current: EventScope? = eventScope
    var isEventScope = true

    while (current != null) {
      val bucket = bucketsByScope[current.id]
      if (bucket != null) {
        if (isEventScope) {
          val exact = bucket.exact
          for (index in exact.indices) {
            action(exact[index].value)
            visited++
          }
        }

        val descendants = bucket.descendants
        for (index in descendants.indices) {
          action(descendants[index].value)
          visited++
        }
      }
      isEventScope = false
      current = current.parent
    }

    return visited
  }

  /**
   * Visits a stable routing snapshot while allowing the action to suspend.
   *
   * This is the allocation-free dispatch path for producers that must apply suspending
   * backpressure to several matching partitions. The snapshot is captured once; concurrent
   * registration changes affect the next dispatch, while values already in this snapshot remain
   * visible until this traversal completes. No registry lock is held across [action].
   *
   * @return the number of values visited.
   */
  internal suspend fun forEachMatchingSuspending(
    topicId: String,
    eventScope: EventScope,
    action: suspend (T) -> Unit,
  ): Int {
    val topicSnapshot = routingSnapshot[topicId] ?: return 0
    validateTopology(topicId, topicSnapshot.topologies, eventScope)
    val bucketsByScope = topicSnapshot.buckets
    var visited = 0
    var current: EventScope? = eventScope
    var isEventScope = true

    while (current != null) {
      val bucket = bucketsByScope[current.id]
      if (bucket != null) {
        if (isEventScope) {
          val exact = bucket.exact
          for (index in exact.indices) {
            action(exact[index].value)
            visited++
          }
        }

        val descendants = bucket.descendants
        for (index in descendants.indices) {
          action(descendants[index].value)
          visited++
        }
      }
      isEventScope = false
      current = current.parent
    }

    return visited
  }

  /** Removes every registration and publishes an empty routing snapshot. */
  public fun clear() {
    synchronized(writerLock) {
      if (registrations.isEmpty()) return
      registrations.clear()
      mutableTopics.clear()
      mutableTopologies.clear()
      publishSnapshot()
    }
  }

  private fun remove(id: Long): Boolean = synchronized(writerLock) {
    if (!removeRegistrationLocked(id)) return@synchronized false
    publishSnapshot()
    true
  }

  /**
   * Removes a batch with one pass over each affected bucket and publishes one routing snapshot.
   *
   * Filtering each bucket once is important: repeatedly removing individual IDs from the same
   * ArrayList would turn a large batch close into quadratic work.
   */
  private fun removeAll(ids: List<Long>) {
    synchronized(writerLock) {
      if (ids.isEmpty()) return@synchronized

      val removedIds = HashSet<Long>(ids.size)
      val removed = ArrayList<Registration<T>>(ids.size)
      val affectedBuckets = HashSet<RegistrationBucketKey>()
      val affectedTopics = HashSet<String>()

      for (id in ids) {
        val registration = registrations.remove(id) ?: continue
        removedIds += id
        removed += registration
        affectedBuckets += RegistrationBucketKey(
          registration.topicId,
          registration.scopeId,
          registration.mode,
        )
        affectedTopics += registration.topicId
      }
      if (removed.isEmpty()) return@synchronized

      // Release topology references for every removed registration.
      for (registration in removed) {
        val topicTopology = mutableTopologies[registration.topicId]
        for (entry in registration.topology) {
          val topology = topicTopology?.get(entry.id) ?: continue
          topology.referenceCount--
          check(topology.referenceCount >= 0) { "Scope topology reference count underflow" }
          if (topology.referenceCount == 0) topicTopology.remove(entry.id)
        }
      }

      // Each exact/descendant bucket is compacted at most once for this batch.
      for (key in affectedBuckets) {
        val topicBuckets = mutableTopics[key.topicId] ?: continue
        val bucket = topicBuckets[key.scopeId] ?: continue
        when (key.mode) {
          EventScopeMatcher.Mode.EXACT ->
            bucket.exact.removeAll { it.id in removedIds }
          EventScopeMatcher.Mode.SELF_AND_DESCENDANTS ->
            bucket.descendants.removeAll { it.id in removedIds }
        }
        if (bucket.isEmpty) topicBuckets.remove(key.scopeId)
        if (topicBuckets.isEmpty()) mutableTopics.remove(key.topicId)
      }

      for (topicId in affectedTopics) {
        if (mutableTopologies[topicId]?.isEmpty() == true) {
          mutableTopologies.remove(topicId)
        }
      }
      publishSnapshot()
    }
  }

  /** Must be called under [writerLock]. */
  private fun removeRegistrationLocked(id: Long): Boolean {
    val registration = registrations.remove(id) ?: return false
    val topicBuckets = mutableTopics[registration.topicId]
    val bucket = topicBuckets?.get(registration.scopeId)

    if (bucket != null) {
      when (registration.mode) {
        EventScopeMatcher.Mode.EXACT -> bucket.exact.removeAll { it.id == id }
        EventScopeMatcher.Mode.SELF_AND_DESCENDANTS ->
          bucket.descendants.removeAll { it.id == id }
      }
      if (bucket.isEmpty) topicBuckets.remove(registration.scopeId)
      if (topicBuckets.isEmpty()) mutableTopics.remove(registration.topicId)
    }

    val topicTopology = mutableTopologies[registration.topicId]
    for (entry in registration.topology) {
      val topology = topicTopology?.get(entry.id) ?: continue
      topology.referenceCount--
      check(topology.referenceCount >= 0) { "Scope topology reference count underflow" }
      if (topology.referenceCount == 0) topicTopology.remove(entry.id)
    }
    if (topicTopology?.isEmpty() == true) mutableTopologies.remove(registration.topicId)
    return true
  }

  /** Must be called under [writerLock]. */
  private fun publishSnapshot() {
    val topics = HashMap<String, TopicSnapshot<T>>(mutableTopics.size)
    for ((topicId, mutableBuckets) in mutableTopics) {
      val buckets = HashMap<ScopeId, ScopeBucket<T>>(mutableBuckets.size)
      for ((scopeId, bucket) in mutableBuckets) {
        buckets[scopeId] = ScopeBucket(
          exact = bucket.exact.toTypedArray(),
          descendants = bucket.descendants.toTypedArray(),
        )
      }
      val topologies = HashMap<ScopeId, ScopeTopologyEntry>(
        mutableTopologies[topicId]?.size ?: 0,
      )
      mutableTopologies[topicId]?.forEach { (scopeId, topology) ->
        topologies[scopeId] = topology.topology
      }
      topics[topicId] = TopicSnapshot(buckets, topologies)
    }

    routingSnapshot = topics
    registrationsSnapshotSize = registrations.size
  }

  private fun validateTopology(
    topicId: String,
    knownTopologies: Map<ScopeId, ScopeTopologyEntry>,
    eventScope: EventScope,
  ) {
    var current: EventScope? = eventScope
    while (current != null) {
      val known = knownTopologies[current.id]
      if (
        known != null &&
        (known.type != current.type || known.parentId != current.parent?.id)
      ) {
        throw IllegalArgumentException(
          "Conflicting event scope topology for topic '$topicId' and scope '" +
            current.id.value + "': registeredType=" + known.type +
            ", registeredParent=" + known.parentId +
            ", eventType=" + current.type +
            ", eventParent=" + current.parent?.id
        )
      }
      current = current.parent
    }
  }

  private fun EventScope.topologyEntries(): List<ScopeTopologyEntry> {
    val entries = ArrayList<ScopeTopologyEntry>()
    var current: EventScope? = this
    while (current != null) {
      entries += current.toTopologyEntry()
      current = current.parent
    }
    return entries
  }

  private fun EventScope.toTopologyEntry(): ScopeTopologyEntry =
    ScopeTopologyEntry(id, type, parent?.id)

  private data class RegistrationBucketKey(
    val topicId: String,
    val scopeId: ScopeId,
    val mode: EventScopeMatcher.Mode,
  )

  private data class PreparedRegistration<T : Any>(
    val specification: SubscriptionSpec<T>,
    val topology: List<ScopeTopologyEntry>,
  )

  private data class Registration<T : Any>(
    val id: Long,
    val topicId: String,
    val scopeId: ScopeId,
    val mode: EventScopeMatcher.Mode,
    val value: T,
    val topology: List<ScopeTopologyEntry>,
  )

  private class MutableBucket<T : Any> {
    val exact = ArrayList<Registration<T>>()
    val descendants = ArrayList<Registration<T>>()
    val isEmpty: Boolean
      get() = exact.isEmpty() && descendants.isEmpty()
  }

  private class ScopeBucket<T : Any>(
    val exact: Array<Registration<T>>,
    val descendants: Array<Registration<T>>,
  )

  private class TopicSnapshot<T : Any>(
    val buckets: Map<ScopeId, ScopeBucket<T>>,
    val topologies: Map<ScopeId, ScopeTopologyEntry>,
  )

  private data class ScopeTopologyEntry(
    val id: ScopeId,
    val type: EventScopeType,
    val parentId: ScopeId?,
  )

  private class MutableTopology(
    val topology: ScopeTopologyEntry,
    var referenceCount: Int,
  )
}

/**
 * Idempotent registration lease returned by [SubscriptionRegistry.register].
 *
 * Closing the lease removes its value from future dispatch snapshots. A dispatch already in
 * progress may still visit the value because it captured the previous immutable snapshot.
 */
public class SubscriptionRegistration internal constructor(
  private val unregister: () -> Unit,
) : AutoCloseable {
  private val closed = AtomicBoolean(false)

  public val isClosed: Boolean
    get() = closed.get()

  override fun close() {
    if (closed.compareAndSet(false, true)) unregister()
  }
}
