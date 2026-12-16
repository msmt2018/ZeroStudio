package com.zerostudio.idea.actions.core.task

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionResult
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionTaskTest {
  private fun task(id: String) = ActionTask(
    request = ActionExecutionRequest(
      actionId = ActionId("editor.action"),
      taskId = ActionTaskId(id),
      context = ActionContext(
        id = ActionContextId("editor.session"),
        revision = ActionRevision(1L),
      ),
      source = ActionSource.PROGRAMMATIC,
    ),
    providerId = ActionProviderId("editor.core"),
    ownerId = "owner.editor",
  )

  @Test
  fun cancellationRequestedBeforeJobAttachmentIsRetainedAndApplied() {
    val task = task("task.cancel-before-attach")
    val job = Job()

    assertTrue(task.cancel(ActionCancellation.PROVIDER_UNREGISTERED))
    task.attach(job)

    assertTrue(job.isCancelled)
    assertEquals(ActionCancellation.PROVIDER_UNREGISTERED, task.requestedCancellation)
  }

  @Test
  fun cancellationAfterCompletionReturnsFalse() {
    val task = task("task.cancel-after-complete")
    assertTrue(task.complete(ActionResult.Success()))

    assertFalse(task.cancel())
    assertEquals(ActionResult.Success(), runBlocking { task.await() })
  }

  @Test
  fun awaitResumesOnlyAfterTerminalStateHasBeenPublished() = runBlocking {
    val task = task("task.terminal-publication")

    assertTrue(task.complete(ActionResult.Success()))

    assertEquals(ActionResult.Success(), task.await())
    assertEquals(ActionTaskStatus.SUCCEEDED, task.state.value.status)
    assertEquals(1f, task.state.value.progress)
    assertEquals(ActionResult.Success(), task.state.value.result)
  }

  @Test
  fun progressUpdatesAfterCompletionAreIgnored() {
    val task = task("task.progress-after-complete")
    task.reportProgress(0.5f, "Working")
    assertTrue(task.complete(ActionResult.Failure(
      com.zerostudio.idea.actions.core.result.ActionFailure("test.failure", "Expected failure")
    )))
    val terminal = task.state.value

    task.reportProgress(0.9f, "Late update")

    assertEquals(terminal, task.state.value)
  }

  @Test
  fun taskRecordsQueueStartAndCompletionBoundaries() {
    val task = task("task.timing-boundaries")
    val created = task.state.value.createdAt

    assertTrue(task.markRunning())
    val started = requireNotNull(task.state.value.startedAt)
    assertTrue(started >= created)
    assertTrue(task.complete(ActionResult.Success()))

    val completed = requireNotNull(task.state.value.completedAt)
    assertTrue(completed >= started)
    assertEquals(completed, task.state.value.updatedAt)
  }

}
