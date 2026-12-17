package com.zerostudio.idea.flow.event.runtime.hub

import com.zerostudio.idea.flow.event.core.api.ScopedEventBus
import com.zerostudio.idea.flow.event.core.model.ScopeId
import com.zerostudio.idea.flow.event.runtime.monitoring.RuntimeEventObserver
import kotlinx.coroutines.CoroutineScope

/**
 * Explicit dependencies and lifecycle adapters for one [FlowEventHub].
 *
 * The runtime does not infer bus ownership from [ScopedEventBus]: callers must provide the
 * shutdown and scope-release operations that match their bus implementation. The optional
 * stateful observer is transferred to this Hub and closed with it; it must not be shared between
 * Hubs. The stateless `RuntimeEventObserver.NONE` singleton is safe to share.
 */
public class EventHubConfig(
  public val bus: ScopedEventBus,
  public val parentScope: CoroutineScope,
  public val shutdownBus: suspend () -> Unit,
  public val releaseScope: suspend (ScopeId) -> Boolean,
  public val observer: RuntimeEventObserver = RuntimeEventObserver.NONE,
)
