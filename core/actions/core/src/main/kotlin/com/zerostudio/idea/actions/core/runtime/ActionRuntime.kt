package com.zerostudio.idea.actions.core.runtime

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistration
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistry
import com.zerostudio.idea.actions.core.registry.ActionQuery
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.registry.RegistrySnapshot
import com.zerostudio.idea.shortcuts.core.Shortcut
import com.zerostudio.idea.shortcuts.core.ShortcutRegistrationResult
import com.zerostudio.idea.shortcuts.core.ShortcutRegistry
import com.zerostudio.idea.shortcuts.core.ShortcutCommandId
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.state.ActionStateKey
import com.zerostudio.idea.actions.core.state.ActionStateSnapshot
import com.zerostudio.idea.actions.core.state.DefaultActionStateStore
import com.zerostudio.idea.actions.core.task.ActionTask
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import com.zerostudio.idea.actions.core.tree.DynamicGroupContinuation
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupPageSnapshot
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupProvider
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupRegistry
import kotlinx.coroutines.flow.StateFlow
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeResolver
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ActionDynamicGroupRegistrySnapshot
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the framework-independent Action system services for one application or project scope.
 *
 * A host supplies dispatchers and creates its own [com.zerostudio.idea.actions.core.task.ActionTaskOwner]
 * instances for editor, project, or visible-screen lifetimes. This runtime owns registries and
 * resolver caches, but never owns Android/Compose objects or host lifecycle objects.
 *
 * All registration entry points are serialized against [close]. Resolution captures immutable
 * registry snapshots while the runtime is open; an already-started resolution may finish against
 * those snapshots after close, but no new resolution or registration can begin.
 */
class ActionRuntime(
  dispatchers: ActionExecutionDispatchers,
  maxConcurrentEvaluations: Int = DEFAULT_MAX_CONCURRENT_EVALUATIONS,
  maxCachedTreeSnapshots: Int = DEFAULT_MAX_CACHED_TREE_SNAPSHOTS,
  maxRetainedTasks: Int = DEFAULT_MAX_RETAINED_TASKS,
  maxActiveTasks: Int = DEFAULT_MAX_ACTIVE_TASKS,
  serialStripeCount: Int = DEFAULT_SERIAL_STRIPE_COUNT,
  eventBufferCapacity: Int = DEFAULT_EVENT_BUFFER_CAPACITY,
) : AutoCloseable {
  private val lifecycleLock = Any()
  private val closed = AtomicBoolean(false)

  private val actionRegistry = DefaultActionRegistry()
  private val actionStateStore = DefaultActionStateStore()
  private val taskRegistry = ActionTaskRegistry(
    maxRetainedTasks = maxRetainedTasks,
    maxActiveTasks = maxActiveTasks,
  )
  val dispatcher = ActionDispatcher(
    registry = actionRegistry,
    dispatchers = dispatchers,
    taskRegistry = taskRegistry,
    serialStripeCount = serialStripeCount,
    eventBufferCapacity = eventBufferCapacity,
  )
  private val providerRegistry = ActionProviderRegistry(actionRegistry, taskRegistry)
  private val dynamicGroupRegistry = ActionDynamicGroupRegistry()
  private val shortcutRegistry = ShortcutRegistry()
  private val treeResolver = ActionTreeResolver(
    evaluationDispatcher = dispatchers.cpu,
    maxConcurrentEvaluations = maxConcurrentEvaluations,
    maxCachedSnapshots = maxCachedTreeSnapshots,
  )

  init {
    require(maxConcurrentEvaluations > 0) {
      "maxConcurrentEvaluations must be positive"
    }
    require(maxCachedTreeSnapshots >= 0) {
      "maxCachedTreeSnapshots cannot be negative"
    }
  }

  /** Read-only, versioned views; mutations are available only through this runtime. */
  val actionSnapshots: StateFlow<RegistrySnapshot> = actionRegistry.snapshots
  val actionStateSnapshots: StateFlow<ActionStateSnapshot> = actionStateStore.snapshots
  val taskSnapshots: StateFlow<List<ActionTask>> = taskRegistry.tasks
  val maxActiveTasks: Int get() = taskRegistry.maxActiveTasks
  val activeTaskCount: Int get() = taskRegistry.activeCount
  val shortcutSnapshot get() = synchronized(lifecycleLock) {
    ensureOpen()
    shortcutRegistry.snapshot()
  }
  val cachedTreeSnapshotCount: Int get() = treeResolver.cachedSnapshotCount
  val isClosed: Boolean get() = closed.get()

  fun actionState(actionId: ActionId, contextId: ActionContextId): ActionState? =
    actionStateStore.get(ActionStateKey(actionId, contextId))

  fun publishActionState(
    actionId: ActionId,
    contextId: ActionContextId,
    state: ActionState,
  ): ActionState? = synchronized(lifecycleLock) {
    ensureOpen()
    require(actionRegistry.find(actionId) != null) {
      "Cannot publish state for an action that is not registered: $actionId"
    }
    actionStateStore.put(ActionStateKey(actionId, contextId), state)
  }

  fun registerProvider(provider: ActionProvider): ActionProviderRegistration =
    synchronized(lifecycleLock) {
      ensureOpen()
      val registration = providerRegistry.register(provider)
      val actionIds = actionRegistry.query(ActionQuery(providerIds = setOf(provider.id)))
        .mapTo(LinkedHashSet()) { it.definition.id }
      RuntimeProviderRegistration(registration) {
        synchronized(lifecycleLock) {
          // A stale lease must not clear state belonging to a newer registration that reused
          // the same ProviderId and ActionIds after an explicit unregister/register cycle.
          if (!closed.get() && !providerRegistry.contains(provider.id)) {
            actionIds.forEach(actionStateStore::removeAction)
          }
        }
      }
    }

  fun unregisterProvider(providerId: ActionProviderId): Boolean =
    synchronized(lifecycleLock) {
      ensureOpen()
      val actionIds = actionRegistry.query(ActionQuery(providerIds = setOf(providerId)))
        .map { it.definition.id }
      val removed = providerRegistry.unregister(providerId)
      if (removed) actionIds.forEach(actionStateStore::removeAction)
      removed
    }

  fun registerDynamicGroupProvider(provider: ActionDynamicGroupProvider): AutoCloseable =
    synchronized(lifecycleLock) {
      ensureOpen()
      dynamicGroupRegistry.register(provider)
    }

  fun registerShortcut(
    actionId: ActionId,
    shortcut: Shortcut,
  ): ShortcutRegistrationResult = synchronized(lifecycleLock) {
    ensureOpen()
    require(actionRegistry.find(actionId) != null) {
      "Cannot register a shortcut for an action that is not registered: $actionId"
    }
    shortcutRegistry.register(ShortcutCommandId(actionId.value), shortcut)
  }

  suspend fun resolveTree(
    definition: ActionTreeDefinition,
    context: ActionContext,
    captureDiagnostics: Boolean = false,
  ): ActionTreeSnapshot {
    val snapshots = synchronized(lifecycleLock) {
      ensureOpen()
      ResolutionSnapshots(
        actions = actionRegistry.snapshots.value,
        dynamicGroups = dynamicGroupRegistry.snapshot(),
      )
    }
    return treeResolver.resolve(
      definition = definition,
      context = context,
      registry = snapshots.actions,
      dynamicProviders = snapshots.dynamicGroups,
      captureDiagnostics = captureDiagnostics,
    )
  }

  suspend fun resolveNextPage(
    continuation: DynamicGroupContinuation,
    definition: ActionTreeDefinition,
    context: ActionContext,
  ): ActionDynamicGroupPageSnapshot {
    val snapshots = synchronized(lifecycleLock) {
      ensureOpen()
      ResolutionSnapshots(
        actions = actionRegistry.snapshots.value,
        dynamicGroups = dynamicGroupRegistry.snapshot(),
      )
    }
    return treeResolver.resolveNextPage(
      continuation = continuation,
      definition = definition,
      context = context,
      registry = snapshots.actions,
      dynamicProviders = snapshots.dynamicGroups,
    )
  }

  fun invalidateContext(contextId: ActionContextId) {
    synchronized(lifecycleLock) {
      ensureOpen()
      actionStateStore.removeContext(contextId)
      treeResolver.invalidateContext(contextId)
    }
  }

  override fun close() {
    val shouldClose = synchronized(lifecycleLock) {
      closed.compareAndSet(false, true)
    }
    if (!shouldClose) return

    var failure: Throwable? = null
    fun closeResource(resource: AutoCloseable) {
      try {
        resource.close()
      } catch (closeFailure: Throwable) {
        if (failure == null) failure = closeFailure
        else failure?.addSuppressed(closeFailure)
      }
    }

    closeResource(providerRegistry)
    closeResource(dynamicGroupRegistry)
    shortcutRegistry.close()
    closeResource(actionStateStore)
    treeResolver.clearCache()
    closeResource(actionRegistry)
    failure?.let { throw it }
  }

  private fun ensureOpen() {
    check(!closed.get()) { "ActionRuntime is closed" }
  }

  private class RuntimeProviderRegistration(
    private val delegate: ActionProviderRegistration,
    private val onClose: () -> Unit,
  ) : ActionProviderRegistration {
    private val closed = AtomicBoolean(false)
    override val providerId: ActionProviderId get() = delegate.providerId
    override val isClosed: Boolean get() = closed.get() || delegate.isClosed

    override fun close() {
      if (closed.compareAndSet(false, true)) {
        try {
          delegate.close()
        } finally {
          onClose()
        }
      }
    }
  }

  private data class ResolutionSnapshots(
    val actions: RegistrySnapshot,
    val dynamicGroups: ActionDynamicGroupRegistrySnapshot,
  )

  private companion object {
    const val DEFAULT_MAX_CONCURRENT_EVALUATIONS = 8
    const val DEFAULT_MAX_CACHED_TREE_SNAPSHOTS = 256
    const val DEFAULT_MAX_RETAINED_TASKS = 512
    const val DEFAULT_MAX_ACTIVE_TASKS = 256
    const val DEFAULT_SERIAL_STRIPE_COUNT = 128
    const val DEFAULT_EVENT_BUFFER_CAPACITY = 128
  }
}
