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

class EditorSelectionActionProviderTest {
  @Test
  fun providerPublishesStableDefinitionsInDeterministicOrder() {
    val provider = EditorSelectionActionProvider(FakeGateway())
    val handlers = provider.actions().toList()

    assertEquals(
      listOf(
        "ide.editor.selection.select-all",
        "ide.editor.selection.clear",
      ),
      handlers.map { it.definition.id.value },
    )
    assertTrue(handlers.all { it.definition.providerId == provider.id })
    assertTrue(handlers.all { ActionSurface.DROPDOWN_MENU in it.definition.surfaces })
    assertTrue(handlers.all { it.definition.groupId?.value == "ide.editor.selection" })
    assertTrue(handlers.all { it.definition.surfaces.contains(ActionSurface.CONTEXT_MENU) })
  }

  @Test
  fun selectAllIsEnabledOnlyForNonEmptyPartiallySelectedEditableSelectionSurface() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = true,
        hasSelection = true,
        entireDocumentSelected = false,
        canChangeSelection = true,
      ),
    )
    val state = handler(EditorSelectionActionProvider(gateway), SELECT_ALL).evaluate(context())

    assertTrue(state.visible)
    assertTrue(state.enabled)
    assertFalse(state.checked)
    assertEquals(ActionRevision(4L), state.revision)
  }

  @Test
  fun selectAllReportsCheckedAndDisabledWhenWholeDocumentIsAlreadySelected() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = true,
        hasSelection = true,
        entireDocumentSelected = true,
        canChangeSelection = true,
      ),
    )
    val state = handler(EditorSelectionActionProvider(gateway), SELECT_ALL).evaluate(context())

    assertTrue(state.visible)
    assertFalse(state.enabled)
    assertTrue(state.checked)
    assertEquals(null, state.disabledReason)
  }

  @Test
  fun emptyDocumentDisablesSelectAllWithReason() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = false,
        hasSelection = false,
        entireDocumentSelected = false,
        canChangeSelection = true,
      ),
    )
    val state = handler(EditorSelectionActionProvider(gateway), SELECT_ALL).evaluate(context())

    assertTrue(state.visible)
    assertFalse(state.enabled)
    assertNotNull(state.disabledReason)
  }

  @Test
  fun clearSelectionIsVisibleOnlyWhenSelectionExists() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = true,
        hasSelection = false,
        entireDocumentSelected = false,
        canChangeSelection = true,
      ),
    )
    val state = handler(EditorSelectionActionProvider(gateway), CLEAR_SELECTION).evaluate(context())

    assertFalse(state.visible)
    assertFalse(state.enabled)
  }

  @Test
  fun clearSelectionRemainsAvailableWhenHostAllowsSelectionChanges() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = true,
        hasSelection = true,
        entireDocumentSelected = false,
        canChangeSelection = true,
      ),
    )
    val state = handler(EditorSelectionActionProvider(gateway), CLEAR_SELECTION).evaluate(context())

    assertTrue(state.visible)
    assertTrue(state.enabled)
  }

  @Test
  fun selectionCannotBeChangedWhenHostDisallowsIt() = runBlocking {
    val gateway = FakeGateway(
      snapshot = EditorSelectionSnapshot(
        editorAvailable = true,
        documentHasContent = true,
        hasSelection = true,
        entireDocumentSelected = false,
        canChangeSelection = false,
      ),
    )
    val provider = EditorSelectionActionProvider(gateway)

    val selectAll = handler(provider, SELECT_ALL).evaluate(context())
    val clear = handler(provider, CLEAR_SELECTION).evaluate(context())

    assertFalse(selectAll.enabled)
    assertFalse(clear.enabled)
    assertNotNull(selectAll.disabledReason)
    assertNotNull(clear.disabledReason)
  }

  @Test
  fun missingEditorSessionNeverCallsGateway() = runBlocking {
    val gateway = FakeGateway()
    val provider = EditorSelectionActionProvider(gateway)
    val missingSession = context(editorSessionId = null)

    val state = handler(provider, SELECT_ALL).evaluate(missingSession)
    val result = handler(provider, SELECT_ALL).execute(request(SELECT_ALL, missingSession))

    assertFalse(state.visible)
    assertFalse(state.enabled)
    assertTrue(result is ActionResult.Failure)
    assertTrue(gateway.inspections.isEmpty())
    assertTrue(gateway.executions.isEmpty())
  }

  @Test
  fun executeDelegatesOperationAndPreservesHostResult() = runBlocking {
    val gateway = FakeGateway()
    val provider = EditorSelectionActionProvider(gateway)
    val currentContext = context()

    val result = handler(provider, CLEAR_SELECTION).execute(
      request(CLEAR_SELECTION, currentContext),
    )

    assertEquals(ActionResult.Success(), result)
    assertEquals(
      listOf(EditorSelectionOperation.CLEAR_SELECTION to currentContext),
      gateway.executions,
    )
  }

  @Test
  fun mismatchedActionIdIsRejectedBeforeHostInvocation() = runBlocking {
    val gateway = FakeGateway()
    val provider = EditorSelectionActionProvider(gateway)

    val result = handler(provider, SELECT_ALL).execute(
      request(CLEAR_SELECTION, context()),
    )

    assertTrue(result is ActionResult.Failure)
    assertTrue(gateway.executions.isEmpty())
  }

  @Test(expected = CancellationException::class)
  fun cancellationPropagatesUnchanged(): Unit = runBlocking<Unit> {
    val gateway = FakeGateway().apply { cancelExecution = true }
    val provider = EditorSelectionActionProvider(gateway)

    handler(provider, SELECT_ALL).execute(request(SELECT_ALL, context()))
  }

  private fun handler(
    provider: EditorSelectionActionProvider,
    actionId: String,
  ) = provider.actions().single { it.definition.id.value == actionId }

  private fun request(actionId: String, context: ActionContext) = ActionExecutionRequest(
    actionId = ActionId(actionId),
    taskId = ActionTaskId("selection-task"),
    context = context,
    source = ActionSource.CONTEXT_MENU,
  )

  private fun context(
    revision: Long = 4L,
    editorSessionId: String? = "editor-session-1",
  ) = ActionContext(
    id = ActionContextId("editor-session-1"),
    revision = ActionRevision(revision),
    editorSessionId = editorSessionId,
  )

  private class FakeGateway(
    var snapshot: EditorSelectionSnapshot = EditorSelectionSnapshot(
      editorAvailable = true,
      documentHasContent = true,
      hasSelection = true,
      entireDocumentSelected = false,
      canChangeSelection = true,
    ),
  ) : EditorSelectionGateway {
    val inspections = mutableListOf<ActionContext>()
    val executions = mutableListOf<Pair<EditorSelectionOperation, ActionContext>>()
    var cancelExecution = false

    override suspend fun inspect(context: ActionContext): EditorSelectionSnapshot {
      inspections += context
      return snapshot
    }

    override suspend fun execute(
      operation: EditorSelectionOperation,
      context: ActionContext,
    ): ActionResult {
      if (cancelExecution) throw CancellationException("cancelled by test")
      executions += operation to context
      return ActionResult.Success()
    }
  }

  private companion object {
    const val SELECT_ALL = "ide.editor.selection.select-all"
    const val CLEAR_SELECTION = "ide.editor.selection.clear"
  }
}
