package com.zerostudio.idea.flow.event.runtime.operation

import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.runtime.internal.isOwnedBy
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference

/**
 * Registers the executor-owned Jobs whose lifecycle belongs to a Domain.
 *
 * Worker Jobs must be descendants of [ownerJob]. This closes the ownership boundary without
 * launching business work or making Runtime responsible for executor semantics.
 */
public class OperationLifecycleRegistry internal constructor(
  private val ownerJob: Job,
) {
  private val mutex = Mutex()
  private val operations = ConcurrentHashMap<OperationId, OperationHandle>()
  private val stateRef = AtomicReference(OperationRegistryState.OPEN)
  private val closeCompleted = CompletableDeferred<Unit>()

  public val state: OperationRegistryState
    get() = stateRef.get()

  public val size: Int
    get() = operations.size

  public suspend fun register(id: OperationId, worker: Job): OperationHandle = mutex.withLock {
    check(stateRef.get() == OperationRegistryState.OPEN && ownerJob.isActive) {
      "Cannot register an operation on an inactive domain"
    }
    require(worker.isOwnedBy(ownerJob)) {
      "Operation worker must be owned by this domain"
    }
    check(!worker.isCompleted) { "Cannot register an already completed operation worker" }
    check(!operations.containsKey(id)) { "Operation '${id.value}' is already registered" }

    val handle = OperationHandle(id, worker) { completed ->
      operations.remove(id, completed)
    }
    operations[id] = handle
    handle.observeWorkerCompletion()
    handle
  }

  public fun find(id: OperationId): OperationHandle? = operations[id]

  public suspend fun close() {
    val callerJob = currentCoroutineContext()[Job]
    check(!callerJob.isOwnedBy(ownerJob)) {
      "An operation registry cannot be closed from its owned coroutine hierarchy"
    }

    val activeOperations = mutex.withLock {
      when (stateRef.get()) {
        OperationRegistryState.CLOSED, OperationRegistryState.CLOSING -> null
        OperationRegistryState.OPEN -> {
          stateRef.set(OperationRegistryState.CLOSING)
          operations.values.toList()
        }
      }
    }

    if (activeOperations == null) {
      closeCompleted.await()
      return
    }

    var failure: Throwable? = null
    withContext(NonCancellable) {
      for (operation in activeOperations) {
        try {
          operation.cancelAndJoin()
        } catch (cause: Throwable) {
          failure = mergeFailure(failure, cause)
        }
      }
      operations.clear()
      stateRef.set(OperationRegistryState.CLOSED)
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
