package com.zerostudio.idea.actions.core.feature.editor

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.result.ActionResult
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorHistoryActionProviderTest {
  @Test
  fun providerPublishesStableUndoRedoDefinitions() {
    val provider = EditorHistoryActionProvider(FakeGateway())
    val actions = provider.actions().toList()

    assertEquals(
      listOf(EditorActionIds.UNDO, EditorActionIds.REDO),
      actions.map { it.definition.id },
    )
    assertTrue(actions.all { it.definition.providerId == provider.id })
    assertTrue(actions.all { ActionSurface.DROPDOWN_MENU in it.definition.surfaces })
    assertTrue(actions.all { it.definition.groupId?.value == "ide.editor.history" })
    assertTrue(actions.all { !it.definition.capabilities.isIdempotent })
  }

  @Test
  fun availabilityReflectsAuthoritativeHistorySnapshot() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorHistorySnapshot(editorAvailable = true, canUndo = true, canRedo = false),
    )
    val provider = EditorHistoryActionProvider(gateway)
    val context = context(revision = 9L)

    val undo = handler(provider, EditorActionIds.UNDO).evaluate(context)
    val redo = handler(provider, EditorActionIds.REDO).evaluate(context)

    assertTrue(undo.visible)
    assertTrue(undo.enabled)
    assertEquals(ActionRevision(9L), undo.revision)
    assertTrue(redo.visible)
    assertFalse(redo.enabled)
    assertNotNull(redo.disabledReason)
    assertEquals(listOf(context, context), gateway.inspections)
  }

  @Test
  fun unavailableEditorHidesHistoryActionsAndDoesNotPermitExecution() = runBlocking {
    val gateway = FakeGateway(snapshot = EditorHistorySnapshot.Unavailable)
    val provider = EditorHistoryActionProvider(gateway)
    val missing = context(editorSessionId = null)

    val state = handler(provider, EditorActionIds.UNDO).evaluate(missing)
    val result = handler(provider, EditorActionIds.UNDO).execute(request(EditorActionIds.UNDO, missing))

    assertFalse(state.visible)
    assertFalse(state.enabled)
    assertTrue(result is ActionResult.Failure)
    assertTrue(gateway.inspections.isEmpty())
    assertTrue(gateway.executions.isEmpty())
  }

  @Test
  fun executionDelegatesExactHistoryOperationAndContext() = runBlocking {
    val gateway = FakeGateway()
    val provider = EditorHistoryActionProvider(gateway)
    val context = context()

    assertEquals(
      ActionResult.Success(),
      handler(provider, EditorActionIds.UNDO).execute(request(EditorActionIds.UNDO, context)),
    )
    assertEquals(
      ActionResult.Success(),
      handler(provider, EditorActionIds.REDO).execute(request(EditorActionIds.REDO, context)),
    )
    assertEquals(
      listOf(EditorHistoryOperation.UNDO to context, EditorHistoryOperation.REDO to context),
      gateway.executions,
    )
  }

  @Test
  fun actionMismatchIsRejectedBeforeGatewayExecution() = runBlocking {
    val gateway = FakeGateway()
    val provider = EditorHistoryActionProvider(gateway)

    val result = handler(provider, EditorActionIds.UNDO).execute(
      request(EditorActionIds.REDO, context()),
    )

    assertTrue(result is ActionResult.Failure)
    assertTrue(gateway.executions.isEmpty())
  }

  @Test(expected = CancellationException::class)
  fun cancellationPropagatesUnchanged(): Unit = runBlocking<Unit> {
    val gateway = FakeGateway().apply { cancelExecution = true }
    val provider = EditorHistoryActionProvider(gateway)
    handler(provider, EditorActionIds.UNDO).execute(request(EditorActionIds.UNDO, context()))
  }

  private fun request(actionId: ActionId, context: ActionContext) = ActionExecutionRequest(
    actionId = actionId,
    taskId = ActionTaskId("history-task"),
    context = context,
    source = ActionSource.CONTEXT_MENU,
  )

  private fun handler(provider: EditorHistoryActionProvider, id: ActionId) =
    provider.actions().single { it.definition.id == id }

  private fun context(
    revision: Long = 1L,
    editorSessionId: String? = "editor-session-1",
  ) = ActionContext(
    id = ActionContextId("editor-session-1"),
    revision = ActionRevision(revision),
    editorSessionId = editorSessionId,
  )

  private class FakeGateway(
    var snapshot: EditorHistorySnapshot = EditorHistorySnapshot(
      editorAvailable = true,
      canUndo = true,
      canRedo = true,
    ),
  ) : EditorHistoryGateway {
    val inspections = mutableListOf<ActionContext>()
    val executions = mutableListOf<Pair<EditorHistoryOperation, ActionContext>>()
    var cancelExecution = false

    override suspend fun inspect(context: ActionContext): EditorHistorySnapshot {
      inspections += context
      return snapshot
    }

    override suspend fun execute(
      operation: EditorHistoryOperation,
      context: ActionContext,
    ): ActionResult {
      if (cancelExecution) throw CancellationException("cancelled by test")
      executions += operation to context
      return ActionResult.Success()
    }
  }
}
