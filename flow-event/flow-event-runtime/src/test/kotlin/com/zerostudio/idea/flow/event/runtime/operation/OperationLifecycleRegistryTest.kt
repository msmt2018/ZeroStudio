package com.zerostudio.idea.flow.event.runtime.operation

import com.zerostudio.idea.flow.event.contracts.common.FailureCode
import com.zerostudio.idea.flow.event.contracts.common.OperationId
import com.zerostudio.idea.flow.event.contracts.common.ProgressSnapshot
import com.zerostudio.idea.flow.event.core.internal.InMemoryEventBus
import com.zerostudio.idea.flow.event.runtime.domain.DomainState
import com.zerostudio.idea.flow.event.runtime.hub.FlowEventHub
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OperationLifecycleRegistryTest {
  @Test
  fun tracksExecutorStateAndRemovesTerminalOperation() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }

    try {
      val handle = domain.registerOperation(OperationId("build-1"), worker)
      assertSame(handle, domain.findOperation(OperationId("build-1")))
      handle.markQueued()
      worker.start()
      handle.markRunning()
      handle.reportProgress(ProgressSnapshot(completedUnits = 1, totalUnits = 3))

      handle.finish(OperationOutcome.Partial(FailureCode.RESOURCE_UNAVAILABLE))

      assertEquals(OperationState.PARTIAL, handle.snapshot.value.state)
      assertEquals(
        OperationOutcome.Partial(FailureCode.RESOURCE_UNAVAILABLE),
        handle.snapshot.value.outcome,
      )
      assertEquals(0, domain.activeOperationCount)
      assertTrue(worker.isActive)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun cancellationRequestCancelsWorkerAndTerminalStateTracksCompletion() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }

    try {
      val handle = domain.registerOperation(OperationId("search-1"), worker)
      worker.start()
      handle.markRunning()

      handle.requestCancellation()
      handle.requestCancellation()
      worker.join()

      assertEquals(OperationState.CANCELLED, handle.snapshot.value.state)
      assertEquals(OperationOutcome.Cancelled, handle.snapshot.value.outcome)
      assertEquals(0, domain.activeOperationCount)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun domainCloseCancelsAndJoinsRegisteredOperations() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }
    val handle = domain.registerOperation(OperationId("terminal-session"), worker)
    worker.start()
    handle.markRunning()

    try {
      domain.close()

      assertFalse(worker.isActive)
      assertEquals(OperationState.CANCELLED, handle.snapshot.value.state)
      assertEquals(DomainState.CLOSED, domain.state)
      assertEquals(0, domain.activeOperationCount)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun validatesOwnershipAndRejectsDuplicateActiveIds() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val first = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }
    val duplicate = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }
    val foreign = CoroutineScope(SupervisorJob() + Dispatchers.Default)
      .launch(start = kotlinx.coroutines.CoroutineStart.LAZY) { awaitCancellation() }

    try {
      domain.registerOperation(OperationId("same-id"), first)
      assertRejected { domain.registerOperation(OperationId("same-id"), duplicate) }
      assertRejected { domain.registerOperation(OperationId("foreign"), foreign) }
      assertEquals(1, domain.activeOperationCount)
    } finally {
      first.cancel()
      duplicate.cancel()
      foreign.cancel()
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun rejectsInvalidTransitionsAndRegressingProgress() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      awaitCancellation()
    }

    try {
      val handle = domain.registerOperation(OperationId("index-1"), worker)
      assertRejected { handle.markPaused() }
      worker.start()
      handle.markRunning()
      handle.reportProgress(ProgressSnapshot(2, 5))
      assertRejected { handle.reportProgress(ProgressSnapshot(1, 5)) }
      assertRejected { handle.reportProgress(ProgressSnapshot(3, 6)) }
      assertRejected { handle.reportProgress(ProgressSnapshot(3, null)) }
      handle.finish(OperationOutcome.Completed)
      assertRejected { handle.finish(OperationOutcome.Cancelled) }
      handle.requestCancellation()
      assertEquals(OperationState.COMPLETED, handle.snapshot.value.state)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun cancelAndJoinRejectsCallsFromWorkerDescendants() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val failure = CompletableDeferred<Throwable>()
    lateinit var handle: OperationHandle
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
      launch {
        try {
          handle.cancelAndJoin()
        } catch (cause: Throwable) {
          failure.complete(cause)
        }
      }.join()
      handle.finish(OperationOutcome.Completed)
    }

    try {
      handle = domain.registerOperation(OperationId("self-join"), worker)
      worker.start()

      assertTrue(failure.await() is IllegalStateException)
      worker.join()
      assertEquals(OperationState.COMPLETED, handle.snapshot.value.state)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  @Test
  fun workerWithoutReportedOutcomeFailsExplicitly() = runBlocking {
    val parentJob = SupervisorJob()
    val hub = createHub(parentJob)
    val domain = hub.createRootDomain("app")
    val worker = domain.domainScope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {}
    val handle = domain.registerOperation(OperationId("incomplete"), worker)

    try {
      worker.start()
      worker.join()

      assertEquals(OperationState.FAILED, handle.snapshot.value.state)
      assertEquals(OperationOutcome.Failed(FailureCode.INTERNAL), handle.snapshot.value.outcome)
      assertEquals(0, domain.activeOperationCount)
    } finally {
      hub.close()
      parentJob.cancel()
    }
  }

  private fun createHub(parentJob: Job): FlowEventHub {
    val bus = InMemoryEventBus()
    return FlowEventHub(
      bus = bus,
      parentScope = CoroutineScope(parentJob + Dispatchers.Default),
      shutdownBus = { bus.close() },
      releaseScope = { scopeId -> bus.releaseScope(scopeId) },
    )
  }

  private suspend fun assertRejected(block: suspend () -> Any?) {
    var rejected = false
    try {
      block()
    } catch (_: IllegalArgumentException) {
      rejected = true
    } catch (_: IllegalStateException) {
      rejected = true
    }
    assertTrue(rejected)
  }
}
