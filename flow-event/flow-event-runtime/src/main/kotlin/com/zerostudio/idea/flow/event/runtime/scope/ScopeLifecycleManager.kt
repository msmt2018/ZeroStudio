package com.zerostudio.idea.flow.event.runtime.scope

import com.zerostudio.idea.flow.event.core.scope.EventScopeType
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.domain.EventDomain
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

/** Lifecycle of a manager and the child scopes it owns. */
public enum class ScopeManagerState {
  OPEN,
  CLOSING,
  CLOSED,
}

/**
 * Creates and owns direct child domains of one parent domain.
 *
 * A manager fixes the semantic type of the child scopes, preventing callers from accidentally
 * creating an unrelated scope category under the same manager. The Hub remains the ultimate
 * owner and can close these domains independently when an ancestor is shut down.
 */
public abstract class ScopeLifecycleManager protected constructor(
  private val parent: EventDomain,
  private val childType: EventScopeType,
) {
  private val mutex = Mutex()
  private val children = LinkedHashMap<String, EventDomain>()
  private val stateRef = AtomicReference(ScopeManagerState.OPEN)
  private val closeCompleted = CompletableDeferred<Unit>()

  public val state: ScopeManagerState
    get() = when (val managerState = stateRef.get()) {
      ScopeManagerState.OPEN -> when (parent.state) {
        DomainState.OPEN -> ScopeManagerState.OPEN
        DomainState.CLOSING -> ScopeManagerState.CLOSING
        DomainState.CLOSED -> ScopeManagerState.CLOSED
      }
      ScopeManagerState.CLOSING, ScopeManagerState.CLOSED -> managerState
    }

  public suspend fun open(id: String): EventDomain = mutex.withLock {
    check(stateRef.get() == ScopeManagerState.OPEN) {
      "Cannot create a child scope through a closing manager"
    }
    check(parent.state == DomainState.OPEN) {
      "Cannot create a child scope under an inactive parent domain"
    }
    val existing = children[id]
    if (existing != null && existing.state != DomainState.OPEN) {
      children.remove(id, existing)
    }
    check(!children.containsKey(id)) {
      "Child scope '$id' is already managed"
    }
    parent.createChild(id, childType).also { child -> children[id] = child }
  }

  public suspend fun find(id: String): EventDomain? = mutex.withLock {
    if (stateRef.get() != ScopeManagerState.OPEN) return@withLock null
    val child = children[id] ?: return@withLock null
    if (child.state != DomainState.OPEN) {
      children.remove(id, child)
      null
    } else {
      child
    }
  }

  public suspend fun close(id: String): Boolean {
    val callerJob = currentCoroutineContext()[Job]
    val child = mutex.withLock {
      if (stateRef.get() != ScopeManagerState.OPEN) return@withLock null
      children[id]?.also { it.verifyCloseCaller(callerJob) }
    } ?: return false

    try {
      withContext(NonCancellable) { child.close() }
    } finally {
      mutex.withLock { children.remove(id, child) }
    }
    return true
  }

  public suspend fun close() {
    val callerJob = currentCoroutineContext()[Job]
    val childrenToClose = mutex.withLock {
      when (stateRef.get()) {
        ScopeManagerState.CLOSED, ScopeManagerState.CLOSING -> null
        ScopeManagerState.OPEN -> {
          children.values.forEach { child -> child.verifyCloseCaller(callerJob) }
          stateRef.set(ScopeManagerState.CLOSING)
          children.values.toList().asReversed()
        }
      }
    }

    if (childrenToClose == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (child in childrenToClose) {
        try {
          child.close()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }
      mutex.withLock {
        children.clear()
        stateRef.set(ScopeManagerState.CLOSED)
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
