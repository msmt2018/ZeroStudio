package com.zerostudio.idea.flow.event.runtime.hub

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Explicit owner of a set of independently configured hubs.
 *
 * Registration is serialized with shutdown. Once closing starts, lookup returns no hubs and
 * registration is rejected. Shutdown visits every hub in reverse registration order and reports
 * all failures after attempting every close.
 */
public class EventHubRegistry {
  private val mutex = Mutex()
  private val hubs = LinkedHashMap<EventHubId, FlowEventHub>()
  private val stateRef = AtomicReference(EventHubRegistryState.OPEN)
  private val closeCompleted = CompletableDeferred<Unit>()

  public val state: EventHubRegistryState
    get() = stateRef.get()

  /**
   * Samples registered hubs without holding the registry lock while each hub is inspected.
   * Returned counts are observational only and are not admission-control guarantees.
   */
  public suspend fun healthSnapshot(): EventHubRegistryHealthSnapshot {
    val (registryState, registeredHubs) = mutex.withLock {
      stateRef.get() to hubs.values.toList()
    }
    val hubSnapshots = ArrayList<HubHealthSnapshot>(registeredHubs.size)
    for (hub in registeredHubs) {
      hubSnapshots += hub.healthSnapshot()
    }
    return EventHubRegistryHealthSnapshot(
      state = registryState,
      hubs = hubSnapshots,
    )
  }

  public suspend fun create(
    id: EventHubId,
    config: EventHubConfig,
  ): FlowEventHub = mutex.withLock {
    check(stateRef.get() == EventHubRegistryState.OPEN) {
      "Cannot create a hub in a closing registry"
    }
    check(!hubs.containsKey(id)) { "Hub '${id.value}' is already registered" }
    FlowEventHubFactory.create(config).also { hub -> hubs[id] = hub }
  }

  public suspend fun find(id: EventHubId): FlowEventHub? = mutex.withLock {
    if (stateRef.get() != EventHubRegistryState.OPEN) return@withLock null
    val hub = hubs[id] ?: return@withLock null
    if (hub.state == HubState.OPEN) {
      hub
    } else {
      // A parent Job may close a hub independently of this registry. Remove stale entries
      // lazily so lookups never hand callers a terminal hub and IDs can be reused safely.
      hubs.remove(id, hub)
      null
    }
  }

  public suspend fun close() {
    val callerJob = currentCoroutineContext()[Job]
    val hubsToClose = mutex.withLock {
      when (stateRef.get()) {
        EventHubRegistryState.CLOSED, EventHubRegistryState.CLOSING -> null
        EventHubRegistryState.OPEN -> {
          hubs.values.forEach { hub -> hub.verifyCloseCaller(callerJob) }
          stateRef.set(EventHubRegistryState.CLOSING)
          hubs.values.toList().asReversed()
        }
      }
    }

    if (hubsToClose == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (hub in hubsToClose) {
        try {
          hub.close()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }

      mutex.withLock {
        hubs.clear()
        stateRef.set(EventHubRegistryState.CLOSED)
      }
      val closeFailure = failure
      if (closeFailure == null) {
        closeCompleted.complete(Unit)
      } else {
        closeCompleted.completeExceptionally(closeFailure)
      }
    }

    failure?.let { throw it }
  }

  private fun mergeFailure(current: Throwable?, next: Throwable): Throwable {
    if (current == null) return next
    if (current === next) return current
    current.addSuppressed(next)
    return current
  }
}
