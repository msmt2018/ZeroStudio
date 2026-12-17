package com.zerostudio.idea.flow.event.runtime

import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import com.zerostudio.idea.flow.event.runtime.hub.EventHubConfig
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHubFactory
import com.zerostudio.idea.flow.event.runtime.hub.HubState
import com.zerostudio.idea.flow.event.runtime.hub.HubHealthSnapshot
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObserver
import com.zerostudio.idea.flow.event.runtime.monitoring.PeriodicEventSampler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Process-scoped owner for the application event domain and its child domains.
 *
 * The application domain is an anchor for owned workspace, account, and window domains. Its
 * callers must not close it directly; [close] is the single shutdown boundary for this runtime.
 * The supplied coroutine scope remains owned by the caller. The optional observer is transferred
 * to this runtime's Hub and is closed when [close] completes.
 */
public class ApplicationEventRuntime(
  bus: ScopedEventBus,
  parentScope: CoroutineScope,
  shutdownBus: suspend () -> Unit,
  releaseScope: suspend (ScopeId) -> Boolean,
  observer: RuntimeEventObserver = RuntimeEventObserver.NONE,
) {
  private val hub: FlowEventHub =
    FlowEventHubFactory.create(
      EventHubConfig(
        bus = bus,
        parentScope = parentScope,
        shutdownBus = shutdownBus,
        releaseScope = releaseScope,
        observer = observer,
      )
    )
  private val rootMutex = Mutex()
  private var applicationDomain: EventDomain? = null

  public val state: HubState
    get() = hub.state

  /** Returns payload-free resource and optional monitor snapshots. */
  public suspend fun healthSnapshot(): HubHealthSnapshot = hub.healthSnapshot()

  /**
   * Starts the single Hub-owned, non-overlapping periodic sampling loop.
   * The Hub cancels and joins the sampler before releasing Domain and bus resources.
   */
  public suspend fun startPeriodicSampling(
    intervalMillis: Long,
    initialDelayMillis: Long = 0L,
    onSample: suspend (HubHealthSnapshot) -> Unit,
    onFailure: (Exception) -> Unit = {},
  ): PeriodicEventSampler =
    hub.startPeriodicSampling(
      intervalMillis = intervalMillis,
      initialDelayMillis = initialDelayMillis,
      onSample = onSample,
      onFailure = onFailure,
    )

  public suspend fun applicationDomain(): EventDomain = rootMutex.withLock {
    check(hub.state == HubState.OPEN) { "Application event runtime is not open" }
    applicationDomain?.let { existing ->
      check(existing.state == DomainState.OPEN) { "Application root domain is not open" }
      return@withLock existing
    }

    hub
      .createRootDomain(APPLICATION_DOMAIN_ID, EventScopeType.APPLICATION)
      .also { applicationDomain = it }
  }

  public suspend fun close() {
    hub.close()
  }

  public companion object {
    public const val APPLICATION_DOMAIN_ID: String = "application"
  }
}
