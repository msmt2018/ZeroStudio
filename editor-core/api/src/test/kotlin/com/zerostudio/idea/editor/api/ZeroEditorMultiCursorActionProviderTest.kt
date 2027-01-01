package com.zerostudio.idea.editor.api

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZeroEditorMultiCursorActionProviderTest {

    @Test
    fun providerExposesStableActionIdsAndSingleProviderIdentity() {
        val provider = ZeroEditorMultiCursorActionProvider(FakeGateway())

        assertEquals(
            listOf(
                ZeroEditorMultiCursorActionIds.ADD_CURSOR_ABOVE,
                ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW,
                ZeroEditorMultiCursorActionIds.ADD_CURSOR_AT_NEXT_OCCURRENCE,
                ZeroEditorMultiCursorActionIds.CLEAR_SECONDARY_CURSORS,
                ZeroEditorMultiCursorActionIds.MANAGE_CURSORS,
            ),
            provider.actions().map { it.definition.id },
        )
        assertTrue(provider.actions().all { it.definition.providerId == provider.id })
    }

    @Test
    fun evaluateHidesActionsWhenEditorSessionIsUnavailable() = runBlocking {
        val gateway = FakeGateway()
        val provider = ZeroEditorMultiCursorActionProvider(gateway)
        val handler = provider.actions().first()

        val state = handler.evaluate(context(editorSessionId = null))

        assertFalse(state.visible)
        assertFalse(state.enabled)
        assertEquals(0, gateway.inspectCount)
    }

    @Test
    fun evaluateUsesCurrentGatewayCapabilitiesAndContextRevision() = runBlocking {
        val gateway = FakeGateway(
            snapshot = ZeroEditorMultiCursorActionSnapshot(
                editorAvailable = true,
                multiCursorEnabled = true,
                canAddAbove = true,
                canAddBelow = false,
                canAddNextOccurrence = true,
                hasSecondaryCursors = false,
                canManageCursors = true,
            ),
        )
        val provider = ZeroEditorMultiCursorActionProvider(gateway)
        val handlers = provider.actions().associateBy { it.definition.id }

        val above = handlers.getValue(ZeroEditorMultiCursorActionIds.ADD_CURSOR_ABOVE)
            .evaluate(context())
        val below = handlers.getValue(ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW)
            .evaluate(context())
        val clear = handlers.getValue(ZeroEditorMultiCursorActionIds.CLEAR_SECONDARY_CURSORS)
            .evaluate(context())

        assertTrue(above.visible)
        assertTrue(above.enabled)
        assertEquals(ActionRevision(7L), above.revision)
        assertTrue(below.visible)
        assertFalse(below.enabled)
        assertEquals("Cannot add a cursor below the active line", below.disabledReason)
        assertFalse(clear.visible)
        assertFalse(clear.enabled)
        assertEquals(3, gateway.inspectCount)
    }

    @Test
    fun snapshotRejectsCapabilitiesWithoutAnEnabledEditor() {
        val enabledWithoutEditor = runCatching {
            ZeroEditorMultiCursorActionSnapshot(
                editorAvailable = false,
                multiCursorEnabled = true,
                canAddAbove = false,
                canAddBelow = false,
                canAddNextOccurrence = false,
                hasSecondaryCursors = false,
                canManageCursors = false,
            )
        }

        val capabilityWithoutEnablement = runCatching {
            ZeroEditorMultiCursorActionSnapshot(
                editorAvailable = true,
                multiCursorEnabled = false,
                canAddAbove = true,
                canAddBelow = false,
                canAddNextOccurrence = false,
                hasSecondaryCursors = false,
                canManageCursors = false,
            )
        }

        assertTrue(enabledWithoutEditor.isFailure)
        assertTrue(capabilityWithoutEnablement.isFailure)
    }

    @Test
    fun executeRejectsMismatchedActionIdWithoutCallingGateway() = runBlocking {
        val gateway = FakeGateway()
        val handler = ZeroEditorMultiCursorActionProvider(gateway).actions().first()
        val otherActionId = ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW

        val result = handler.execute(request(otherActionId, context()))

        assertTrue(result is ActionResult.Failure)
        assertEquals(0, gateway.executeCount)
    }

    @Test
    fun executeDelegatesToGatewayWithExactOperationAndContext() = runBlocking {
        val gateway = FakeGateway(result = ActionResult.Success())
        val handler = ZeroEditorMultiCursorActionProvider(gateway).actions()
            .first { it.definition.id == ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW }
        val actionContext = context()

        val result = handler.execute(request(handler.definition.id, actionContext))

        assertEquals(ActionResult.Success(), result)
        assertEquals(ZeroEditorMultiCursorOperation.ADD_BELOW, gateway.executedOperation)
        assertTrue(gateway.executedContext === actionContext)
    }

    @Test
    fun executeRejectsMissingSessionWithoutCallingGateway() = runBlocking {
        val gateway = FakeGateway()
        val handler = ZeroEditorMultiCursorActionProvider(gateway).actions().first()

        val result = handler.execute(request(handler.definition.id, context(editorSessionId = null)))

        assertTrue(result is ActionResult.Failure)
        assertEquals(0, gateway.executeCount)
    }

    @Test
    fun cancellationFromGatewayIsNotConvertedIntoActionFailure() = runBlocking {
        val gateway = FakeGateway(throwOnExecute = CancellationException("session closed"))
        val handler = ZeroEditorMultiCursorActionProvider(gateway).actions().first()

        try {
            handler.execute(request(handler.definition.id, context()))
            throw AssertionError("CancellationException must propagate")
        } catch (cancelled: CancellationException) {
            assertEquals("session closed", cancelled.message)
        }
    }

    @Test
    fun runtimeRegistrationLeaseRemovesProviderActionsExactlyOnce() {
        val runtime = ActionRuntime(
            dispatchers = ActionExecutionDispatchers(
                main = Dispatchers.Unconfined,
                cpu = Dispatchers.Unconfined,
                io = Dispatchers.Unconfined,
                inherit = Dispatchers.Unconfined,
            ),
        )
        val registration = runtime.registerZeroEditorMultiCursorActions(FakeGateway())

        assertEquals(5, runtime.actionSnapshots.value.entries.size)
        assertFalse(registration.isClosed)

        registration.close()
        registration.close()

        assertTrue(registration.isClosed)
        assertTrue(runtime.actionSnapshots.value.entries.isEmpty())
        runtime.close()
    }

    private fun context(editorSessionId: String? = "editor-session") = ActionContext(
        id = ActionContextId("editor-context"),
        revision = ActionRevision(7L),
        editorSessionId = editorSessionId,
    )

    private fun request(
        actionId: com.zerostudio.idea.actions.core.model.ActionId,
        context: ActionContext,
    ) = ActionExecutionRequest(
        actionId = actionId,
        taskId = ActionTaskId("multi-cursor-test-task"),
        context = context,
        source = ActionSource.PROGRAMMATIC,
    )

    private class FakeGateway(
        private val snapshot: ZeroEditorMultiCursorActionSnapshot =
            ZeroEditorMultiCursorActionSnapshot.Unavailable,
        private val result: ActionResult = ActionResult.Success(),
        private val throwOnExecute: CancellationException? = null,
    ) : ZeroEditorMultiCursorActionGateway {
        var inspectCount = 0
            private set
        var executeCount = 0
            private set
        var executedOperation: ZeroEditorMultiCursorOperation? = null
            private set
        var executedContext: ActionContext? = null
            private set

        override suspend fun inspect(context: ActionContext): ZeroEditorMultiCursorActionSnapshot {
            inspectCount += 1
            return snapshot
        }

        override suspend fun execute(
            operation: ZeroEditorMultiCursorOperation,
            context: ActionContext,
        ): ActionResult {
            executeCount += 1
            executedOperation = operation
            executedContext = context
            throwOnExecute?.let { throw it }
            return result
        }
    }
}
