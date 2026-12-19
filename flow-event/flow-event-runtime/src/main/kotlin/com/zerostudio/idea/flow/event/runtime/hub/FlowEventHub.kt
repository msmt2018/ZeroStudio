package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScope
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import com.zerostudio.idea.flow.event.runtime.internal.isOwnedBy
import com.zerostudio.idea.flow.event.runtime.internal.mergeFailure
import com.zerostudio.idea.flow.event.runtime.monitoring.EventDropCounter
import com.zerostudio.idea.flow.event.runtime.monitoring.EventMonitor
import com.zerostudio.idea.flow.event.runtime.monitoring.PeriodicEventSampler
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventDeliveryOutcome
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventFailureKind
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventKind
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObservation
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObserver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/**
 * Explicit owner of one scoped event bus and its domain hierarchy.
 *
 * [shutdownBus] and [releaseScope] are mandatory ownership adapters: the Hub never silently
 * assumes that closing its jobs also closes transport resources or releases Core scope state.
 * A parent-scope completion also initiates shutdown from an independently owned cleanup scope.
 * The supplied scope matcher remains routing-only and must not be used as an access-control check.
 * The optional observer is owned and closed by this Hub; its callback is isolated from delivery.
 */
public class FlowEventHub(
  private val bus: ScopedEventBus,
  parentScope: CoroutineScope,
  private val shutdownBus: suspend () -> Unit,
  private val releaseScope: suspend (ScopeId) -> Boolean,
  private val observer: RuntimeEventObserver = RuntimeEventObserver.NONE,
) {
  private val mutex = Mutex()
  private val closeCompleted = CompletableDeferred<Unit>()
  private val hubJob = SupervisorJob(parentScope.coroutineContext[kotlinx.coroutines.Job])
  private val hubScope = CoroutineScope(parentScope.coroutineContext + hubJob)
  private val shutdownOwnerJob = SupervisorJob()
  private val shutdownScope =
    CoroutineScope(parentScope.coroutineContext.minusKey(Job) + shutdownOwnerJob)
  private val domains = LinkedHashMap<String, EventDomain>()
  private val stateRef = AtomicReference(HubState.OPEN)
  private val observerFailures = EventDropCounter()
  private var periodicSampler: PeriodicEventSampler? = null
  @Volatile private var parentCompletionHandle: DisposableHandle? = null

  init {
    parentCompletionHandle = parentScope.coroutineContext[Job]?.invokeOnCompletion {
      shutdownScope.launch { close() }
    }
  }

  public val state: HubState
    get() = stateRef.get()

  /** Whether this Hub has an active observer; callers use this to bypass timing and allocation. */
  internal val isObserving: Boolean
    get() = observer !== RuntimeEventObserver.NONE

  internal fun observationStartNanos(): Long? =
    if (isObserving) System.nanoTime() else null

  /**
   * Starts one Hub-owned periodic health sampler.
   *
   * The callback receives best-effort, payload-free Hub health data. It runs sequentially on the
   * Hub scope and must remain non-blocking; the Hub cancels and joins it before closing Domains.
   * Core queue and Diagnostics projections can be composed by the owner without adding a Runtime
   * dependency on a Diagnostics implementation.
   */
  public suspend fun startPeriodicSampling(
    intervalMillis: Long,
    initialDelayMillis: Long = 0L,
    onSample: suspend (HubHealthSnapshot) -> Unit,
    onFailure: (Exception) -> Unit = {},
  ): PeriodicEventSampler = mutex.withLock {
    check(stateRef.get() == HubState.OPEN && hubJob.isActive) {
      "Cannot start monitoring on an inactive hub"
    }
    check(periodicSampler?.isActive != true) {
      "Periodic monitoring is already active for this hub"
    }
    PeriodicEventSampler(
      ownerScope = hubScope,
      intervalMillis = intervalMillis,
      initialDelayMillis = initialDelayMillis,
      sample = { onSample(healthSnapshot()) },
      onFailure = onFailure,
    ).also { periodicSampler = it }
  }

  /** Returns payload-free health and optional bounded monitoring snapshots. */
  public suspend fun healthSnapshot(): HubHealthSnapshot {
    // Capture registry membership under the Hub lock, but sample each Domain after releasing it.
    // Health reads are diagnostic and best-effort; they must not extend the registry critical section.
    val (hubState, domainReferences) = mutex.withLock {
      stateRef.get() to domains.values.toList()
    }
    val domainSnapshots = domainReferences.map(EventDomain::healthSnapshot)
    return HubHealthSnapshot(
      state = hubState,
      domains = domainSnapshots,
      monitor = (observer as? EventMonitor)?.snapshot(),
      observerFailureCount = observerFailures.value,
    )
  }

  internal fun observe(
    kind: RuntimeEventKind,
    startedAtNanos: Long?,
    topicId: String? = null,
    scopeType: EventScopeType? = null,
    deliveryOutcome: RuntimeEventDeliveryOutcome? = null,
    failure: Throwable? = null,
  ) {
    if (startedAtNanos == null || !isObserving) return
    try {
      val duration = System.nanoTime() - startedAtNanos
      check(duration >= 0L) { "Monotonic observation duration exceeded the supported interval" }
      val observation = RuntimeEventObservation(
        kind = kind,
        durationNanos = duration,
        succeeded = failure == null,
        failureKind = failure?.let(RuntimeEventFailureKind::from),
        topicId = topicId,
        scopeType = scopeType,
        deliveryOutcome = deliveryOutcome,
      )
      observer.onObservation(observation)
    } catch (_: Exception) {
      // Invalid optional observation metadata and observer callback failures must never mask
      // the business operation whose finally block emitted this observation.
      observerFailures.increment()
    }
  }

  public suspend fun createRootDomain(
    id: String,
    type: EventScopeType = EventScopeType.APPLICATION,
  ): EventDomain = mutex.withLock {
    check(stateRef.get() == HubState.OPEN && hubJob.isActive) {
      "Cannot create a domain on an inactive hub"
    }
    val scope = EventScope.of(id, type)
    createDomain(scope = scope, parentDomain = null)
  }

  internal suspend fun createChildDomain(
    parent: EventDomain,
    id: String,
    type: EventScopeType,
  ): EventDomain = mutex.withLock {
    check(stateRef.get() == HubState.OPEN && hubJob.isActive) {
      "Cannot create a domain on an inactive hub"
    }
    check(parent.hub === this && parent.state == DomainState.OPEN) {
      "Parent domain is not open in this hub"
    }
    val scope = EventScope.of(id, type, parent.scope)
    createDomain(scope, parent)
  }

  public suspend fun close() {
    verifyCloseCaller(currentCoroutineContext()[Job])
    val (domainsToClose, samplerToClose) = mutex.withLock {
      when (stateRef.get()) {
        HubState.CLOSED, HubState.CLOSING -> null to null
        HubState.OPEN -> {
          stateRef.set(HubState.CLOSING)
          val orderedDomains = domains.values.toList()
            .sortedByDescending(EventDomain::depth)
            .onEach(EventDomain::markClosing)
          val sampler = periodicSampler
          periodicSampler = null
          orderedDomains to sampler
        }
      }
    }

    if (domainsToClose == null) {
      closeCompleted.await()
      return
    }

    val closeStartedAt = observationStartNanos()
    var failure: Throwable? = null
    withContext(NonCancellable) {
      try {
        samplerToClose?.closeAndJoin()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }
      for (domain in domainsToClose) {
        try {
          domain.closeResources()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }
      try {
        shutdownBus()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }
      try {
        hubJob.cancelAndJoin()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }
      observe(RuntimeEventKind.HUB_CLOSED, closeStartedAt, failure = failure)
      try {
        observer.close()
      } catch (cause: Throwable) {
        failure = mergeFailure(failure, cause)
      }

      mutex.withLock {
        domains.clear()
        stateRef.set(HubState.CLOSED)
      }
      parentCompletionHandle?.dispose()
      parentCompletionHandle = null
      val closeFailure = failure
      if (closeFailure == null) {
        closeCompleted.complete(Unit)
      } else {
        closeCompleted.completeExceptionally(closeFailure)
      }
      shutdownOwnerJob.cancel()
    }

    failure?.let { throw it }
  }

  internal suspend fun closeDomain(domain: EventDomain) {
    val domainsToClose = mutex.withLock {
      when (stateRef.get()) {
        HubState.CLOSING, HubState.CLOSED -> null
        HubState.OPEN -> {
          val registered = domains[domain.scope.id.value]
          if (registered == null) {
            return
          }
          check(registered === domain) { "Domain identity does not match its registered scope" }

          domains.values
            .filter { isDescendantOrSelf(it.scope, domain.scope.id.value) }
            .onEach(EventDomain::markClosing)
            .sortedByDescending(EventDomain::depth)
        }
      }
    }

    if (domainsToClose == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (candidate in domainsToClose) {
        try {
          candidate.closeResources()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }
      mutex.withLock {
        domainsToClose.forEach { domains.remove(it.scope.id.value, it) }
      }
    }

    failure?.let { throw it }
  }

  internal suspend fun releaseScope(scopeId: ScopeId): Boolean = releaseScope.invoke(scopeId)

  internal fun verifyCloseCaller(callerJob: Job?) {
    check(!callerJob.isOwnedBy(hubJob)) {
      "A hub cannot be synchronously closed from its own coroutine hierarchy"
    }
  }

  private fun createDomain(scope: EventScope, parentDomain: EventDomain?): EventDomain {
    check(!domains.containsKey(scope.id.value)) {
      "Scope id '${scope.id.value}' is already registered in this hub"
    }
    val parentScope = parentDomain?.domainScope ?: hubScope
    val depth = parentDomain?.depth?.plus(1) ?: 0
    return EventDomain(
      hub = this,
      bus = bus,
      scope = scope,
      parentScope = parentScope,
      depth = depth,
    ).also { domain ->
      domains[scope.id.value] = domain
      observe(RuntimeEventKind.DOMAIN_CREATED, observationStartNanos(), scopeType = scope.type)
    }
  }

  private fun isDescendantOrSelf(scope: EventScope, ancestorId: String): Boolean {
    var current: EventScope? = scope
    while (current != null) {
      if (current.id.value == ancestorId) return true
      current = current.parent
    }
    return false
  }

}
