package com.zerostudio.idea.flow.event.runtime.domain

import com.zerostudio.idea.flow.event.core.api.Event
import com.zerostudio.idea.flow.event.core.api.EventTopic
import com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult
import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.RequestId
import com.zerostudio.idea.flow.event.core.model.EventEnvelope
import com.zerostudio.idea.flow.event.core.model.EventMetadata
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeMatcher
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionHandle
import com.zerostudio.idea.flow.event.core.subscription.SubscriptionOptions
import com.zerostudio.idea.flow.event.core.subscription.subscribeIn
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import com.zerostudio.idea.flow.event.runtime.internal.isOwnedBy
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventDeliveryOutcome
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventKind
import com.zerostudio.idea.flow.event.runtime.operation.OperationHandle
import com.zerostudio.idea.flow.event.runtime.operation.OperationLifecycleRegistry
import com.zerostudio.idea.flow.event.runtime.resource.ResourceLease
import com.zerostudio.idea.flow.event.runtime.resource.ResourceLeaseRegistry
import com.zerostudio.idea.flow.event.runtime.request.PendingRequest
import com.zerostudio.idea.flow.event.runtime.request.PendingRequestRegistry
import com.zerostudio.idea.flow.event.runtime.subscription.SubscriptionGroup
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.Duration

/**
 * A lifecycle-owned routing boundary for a single immutable [EventScope].
 *
 * Scope matching routes events; it is not an authorization check. A domain accepts publications
 * only when their metadata scope matches its own scope identity.
 */
public class EventDomain internal constructor(
  internal val hub: FlowEventHub,
  internal val bus: ScopedEventBus,
  public val scope: EventScope,
  parentScope: CoroutineScope,
  internal val depth: Int,
) {
  private val gate = Mutex()
  private val lifecycleLock = Any()
  private val closeStarted = AtomicBoolean(false)
  private val closeCompleted = CompletableDeferred<Unit>()
  private val stateRef = AtomicReference(DomainState.OPEN)
  private val activeOperations = LinkedHashSet<Job>()
  private val domainJob = SupervisorJob(parentScope.coroutineContext[kotlinx.coroutines.Job])
  internal val domainScope =
    CoroutineScope(parentScope.coroutineContext + domainJob)
  private val operations = OperationLifecycleRegistry(domainJob)
  private val requests = PendingRequestRegistry(domainScope)
  private val subscriptions = SubscriptionGroup()
  private val resourceLeases = ResourceLeaseRegistry()

  public val state: DomainState
    get() = stateRef.get()

  public suspend fun createChild(
    id: String,
    type: EventScopeType,
  ): EventDomain = hub.createChildDomain(this, id, type)

  public suspend fun <T : Event> publish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): ScopedDeliveryResult {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    var deliveryOutcome: RuntimeEventDeliveryOutcome? = null
    try {
      require(metadata.scopeId.value == scope.id.value) {
        "Event metadata scope does not match domain scope"
      }

      val result = coroutineScope {
        val operation = async(start = CoroutineStart.LAZY) {
          bus.publishScoped(topic, event, scope, metadata)
        }
        val accepted = synchronized(lifecycleLock) {
          if (stateRef.get() == DomainState.OPEN && domainJob.isActive) {
            activeOperations.add(operation)
            true
          } else {
            false
          }
        }
        if (!accepted) {
          operation.cancel()
          operation.join()
          error("Cannot publish through a closing domain")
        }

        try {
          operation.start()
          operation.await()
        } finally {
          synchronized(lifecycleLock) { activeOperations.remove(operation) }
        }
      }
      deliveryOutcome = result.toRuntimeEventDeliveryOutcome()
      return result
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      hub.observe(
        kind = RuntimeEventKind.PUBLISH,
        startedAtNanos = startedAt,
        topicId = topic.id,
        scopeType = scope.type,
        deliveryOutcome = deliveryOutcome,
        failure = failure,
      )
    }
  }

  public fun <T : Event> tryPublish(
    topic: EventTopic<T>,
    event: T,
    metadata: EventMetadata,
  ): ScopedDeliveryResult {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    var deliveryOutcome: RuntimeEventDeliveryOutcome? = null
    try {
      require(metadata.scopeId.value == scope.id.value) {
        "Event metadata scope does not match domain scope"
      }

      val result = synchronized(lifecycleLock) {
        check(stateRef.get() == DomainState.OPEN && domainJob.isActive) {
          "Cannot publish through an inactive domain"
        }
        bus.tryPublishScoped(topic, event, scope, metadata)
      }
      deliveryOutcome = result.toRuntimeEventDeliveryOutcome()
      return result
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      hub.observe(
        kind = RuntimeEventKind.TRY_PUBLISH,
        startedAtNanos = startedAt,
        topicId = topic.id,
        scopeType = scope.type,
        deliveryOutcome = deliveryOutcome,
        failure = failure,
      )
    }
  }

  public suspend fun <T : Event> subscribe(
    topic: EventTopic<T>,
    mode: EventScopeMatcher.Mode = EventScopeMatcher.Mode.EXACT,
    options: SubscriptionOptions<T> = SubscriptionOptions(),
    onEvent: suspend (EventEnvelope<T>) -> Unit,
  ): SubscriptionHandle {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    gate.lock()
    try {
      check(stateRef.get() == DomainState.OPEN && domainJob.isActive) {
        "Cannot subscribe through an inactive domain"
      }
      val handle = bus.subscribeIn(
        topic = topic,
        subscriptionScope = scope,
        mode = mode,
        ownerScope = domainScope,
        options = options,
        onEvent = onEvent,
      )
      subscriptions.add(handle)
      return handle
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      gate.unlock()
      hub.observe(
        kind = RuntimeEventKind.SUBSCRIBE,
        startedAtNanos = startedAt,
        topicId = topic.id,
        scopeType = scope.type,
        failure = failure,
      )
    }
  }

  /**
   * Transfers [releaseResource] ownership to this domain after successful registration.
   *
   * If registration fails, ownership remains with the caller, which must release the resource.
   */
  public suspend fun registerResourceLease(
    id: String,
    releaseResource: suspend () -> Unit,
  ): ResourceLease {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    gate.lock()
    try {
      check(stateRef.get() == DomainState.OPEN && domainJob.isActive) {
        "Cannot register a resource lease on an inactive domain"
      }
      return resourceLeases.register(id, releaseResource)
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      gate.unlock()
      hub.observe(RuntimeEventKind.RESOURCE_LEASE_REGISTERED, startedAt, scopeType = scope.type, failure = failure)
    }
  }

  /**
   * Registers a business-executor Job for lifecycle tracking and domain-owned cancellation.
   *
   * The worker must be a child of this domain's coroutine scope. Runtime does not launch the
   * operation or interpret its result; the executor reports state and terminal outcome through
   * the returned handle.
   */
  public suspend fun registerOperation(
    id: OperationId,
    worker: Job,
  ): OperationHandle {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    gate.lock()
    try {
      check(stateRef.get() == DomainState.OPEN && domainJob.isActive) {
        "Cannot register an operation on an inactive domain"
      }
      return operations.register(id, worker)
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      gate.unlock()
      hub.observe(RuntimeEventKind.OPERATION_REGISTERED, startedAt, scopeType = scope.type, failure = failure)
    }
  }

  /**
   * Opens a correlated request whose deadline and transport cancellation belong to this domain.
   *
   * The caller remains responsible for sending the request and completing the returned handle
   * when its response arrives. Runtime does not retry or interpret request payloads.
   */
  public suspend fun <T : Any> openRequest(
    id: RequestId,
    timeout: Duration,
    cancelTransport: () -> Unit,
  ): PendingRequest<T> {
    val startedAt = System.nanoTime()
    var failure: Throwable? = null
    gate.lock()
    try {
      check(stateRef.get() == DomainState.OPEN && domainJob.isActive) {
        "Cannot open a request on an inactive domain"
      }
      return requests.open(id, timeout, cancelTransport)
    } catch (cause: Throwable) {
      failure = cause
      throw cause
    } finally {
      gate.unlock()
      hub.observe(RuntimeEventKind.REQUEST_OPENED, startedAt, scopeType = scope.type, failure = failure)
    }
  }

  public val activeOperationCount: Int
    get() = operations.size

  public val activeRequestCount: Int
    get() = requests.size

  /**
   * Returns a payload-free, best-effort snapshot of this domain's owned runtime resources.
   * Counts are sampled independently and are intended for diagnostics, not synchronization.
   */
  public fun healthSnapshot(): DomainHealthSnapshot = DomainHealthSnapshot(
    scopeId = scope.id,
    scopeType = scope.type,
    state = stateRef.get(),
    inFlightPublishCount = synchronized(lifecycleLock) { activeOperations.size },
    activeSubscriptionCount = subscriptions.size,
    activeOperationCount = operations.size,
    pendingRequestCount = requests.size,
    resourceLeaseCount = resourceLeases.size,
  )

  public fun findOperation(id: OperationId): OperationHandle? = operations.find(id)

  public fun findRequest(id: RequestId): PendingRequest<*>? = requests.find(id)

  public suspend fun close() {
    verifyCloseCaller(currentCoroutineContext()[Job])
    hub.closeDomain(this)
  }

  internal fun verifyCloseCaller(callerJob: Job?) {
    check(!callerJob.isOwnedBy(domainJob)) {
      "A domain cannot be synchronously closed from its own coroutine hierarchy"
    }
  }

  internal fun markClosing() {
    synchronized(lifecycleLock) {
      stateRef.compareAndSet(DomainState.OPEN, DomainState.CLOSING)
    }
  }

  internal suspend fun closeResources() {
    if (!closeStarted.compareAndSet(false, true)) {
      closeCompleted.await()
      return
    }

    val closeStartedAt = System.nanoTime()
    var failure: Throwable? = null
    withContext(NonCancellable) {
      val operationsToCancel = synchronized(lifecycleLock) { activeOperations.toList() }
      for (operation in operationsToCancel) {
        try {
          operation.cancelAndJoin()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }

      try {
        operations.close()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }

      try {
        requests.close()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }

      gate.lock()
      try {
        try {
          subscriptions.close()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
        try {
          domainJob.cancelAndJoin()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
        try {
          resourceLeases.close()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
        try {
          check(hub.releaseScope(ScopeId(scope.id.value))) {
            "Core event bus still has active subscriptions for scope '${scope.id.value}'"
          }
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
        stateRef.set(DomainState.CLOSED)
      } finally {
        gate.unlock()
      }

      hub.observe(RuntimeEventKind.DOMAIN_CLOSED, closeStartedAt, scopeType = scope.type, failure = failure)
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


private fun com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult.toRuntimeEventDeliveryOutcome(): RuntimeEventDeliveryOutcome =
  when (this) {
    is com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult.Accepted ->
      RuntimeEventDeliveryOutcome.ACCEPTED
    is com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult.PartiallyAccepted ->
      RuntimeEventDeliveryOutcome.PARTIALLY_ACCEPTED
    com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult.NoSubscribers ->
      RuntimeEventDeliveryOutcome.NO_SUBSCRIBERS
    is com.zerostudio.idea.flow.event.core.api.ScopedDeliveryResult.Rejected ->
      RuntimeEventDeliveryOutcome.REJECTED
  }
