package com.zerostudio.idea.actions.compose.templates.panels

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionCancellation
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.task.ActionTaskStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TaskProgressPanelTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun emptyRegistryRendersTheExplicitEmptyState() {
        val actionRegistry = DefaultActionRegistry()
        val dispatcher = dispatcher(actionRegistry)

        composeRule.setContent {
            MaterialTheme {
                TaskProgressPanel(taskRegistry = dispatcher.tasks)
            }
        }

        composeRule.onNodeWithText("Background tasks").assertIsDisplayed()
        composeRule.onNodeWithText("No background tasks").assertIsDisplayed()
        actionRegistry.close()
    }

    @Test
    fun runningTaskCanBeCancelledWithoutPanelOwningItsLifecycle() = runBlocking {
        val actionRegistry = DefaultActionRegistry()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val handler = TestHandler(
            id = "ide.test.task.cancel",
            title = "Cancelable operation",
            execute = {
                started.complete(Unit)
                release.await()
                ActionResult.Success()
            },
        )
        actionRegistry.register(handler)
        val dispatcher = dispatcher(actionRegistry)
        val owner = ActionTaskOwner("task-panel-cancel", dispatcher = Dispatchers.Default)
        val task = (dispatcher.dispatch(request(handler), owner) as ActionDispatchResult.Started).task

        try {
            withTimeout(5_000) { started.await() }
            withTimeout(5_000) {
                while (task.state.value.status != ActionTaskStatus.RUNNING) {
                    kotlinx.coroutines.yield()
                }
            }

            composeRule.setContent {
                MaterialTheme {
                    TaskProgressPanel(taskRegistry = dispatcher.tasks)
                }
            }

            composeRule.onNodeWithText("Cancelable operation").assertIsDisplayed()
            composeRule.onNodeWithText("Running").assertIsDisplayed()
            composeRule.onNodeWithText("Cancel").performClick()

            val result = withTimeout(5_000) { task.await() }
            assertTrue(result is ActionResult.Cancelled)
            assertEquals(ActionCancellation.USER_REQUEST, task.requestedCancellation)
            assertEquals(ActionTaskStatus.CANCELLED, task.state.value.status)
        } finally {
            release.complete(Unit)
            owner.close()
            actionRegistry.close()
        }
    }

    @Test
    fun runningTaskRendersDeterminateProgressAndHostMessage() = runBlocking {
        val actionRegistry = DefaultActionRegistry()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val handler = TestHandler(
            id = "ide.test.task.progress",
            title = "Index project",
            execute = { ActionResult.Success() },
            executeWithContext = { execution ->
                execution.reportProgress(0.42f, "Indexing sources")
                started.complete(Unit)
                release.await()
                ActionResult.Success()
            },
        )
        actionRegistry.register(handler)
        val dispatcher = dispatcher(actionRegistry)
        val owner = ActionTaskOwner("task-panel-progress", dispatcher = Dispatchers.Default)
        val task = (dispatcher.dispatch(request(handler), owner) as ActionDispatchResult.Started).task

        try {
            withTimeout(5_000) { started.await() }
            composeRule.setContent {
                MaterialTheme {
                    TaskProgressPanel(taskRegistry = dispatcher.tasks)
                }
            }
            composeRule.onNodeWithText("Index project").assertIsDisplayed()
            composeRule.onNodeWithText("42%").assertIsDisplayed()
            composeRule.onNodeWithText("Indexing sources").assertIsDisplayed()
            release.complete(Unit)
            assertTrue(withTimeout(5_000) { task.await() } is ActionResult.Success)
        } finally {
            release.complete(Unit)
            owner.close()
            actionRegistry.close()
        }
    }

    @Test
    fun terminalTasksCanBeHiddenAndOwnerFilteringIsEnforced() = runBlocking {
        val actionRegistry = DefaultActionRegistry()
        val first = TestHandler(
            id = "ide.test.task.owner.first",
            title = "First owner task",
            execute = { ActionResult.Success() },
        )
        val second = TestHandler(
            id = "ide.test.task.owner.second",
            title = "Second owner task",
            execute = { ActionResult.Failure(com.zerostudio.idea.actions.core.result.ActionFailure("test.failure", "Read-only file system")) },
        )
        actionRegistry.registerAll(listOf(first, second))
        val dispatcher = dispatcher(actionRegistry)
        val firstOwner = ActionTaskOwner("task-panel-owner-a")
        val secondOwner = ActionTaskOwner("task-panel-owner-b")

        try {
            val firstTask = (dispatcher.dispatch(request(first), firstOwner) as ActionDispatchResult.Started).task
            val secondTask = (dispatcher.dispatch(request(second), secondOwner) as ActionDispatchResult.Started).task
            withTimeout(5_000) {
                firstTask.await()
                secondTask.await()
            }

            composeRule.setContent {
                MaterialTheme {
                    TaskProgressPanel(
                        taskRegistry = dispatcher.tasks,
                        ownerId = firstOwner.id,
                    )
                }
            }
            composeRule.onNodeWithText("First owner task").assertIsDisplayed()
            assertTrue(composeRule.onAllNodesWithText("Second owner task").fetchSemanticsNodes().isEmpty())

            composeRule.setContent {
                MaterialTheme {
                    TaskProgressPanel(taskRegistry = dispatcher.tasks)
                }
            }
            composeRule.onNodeWithText("Failed").assertIsDisplayed()
            composeRule.onNodeWithText("Read-only file system").assertIsDisplayed()

            composeRule.setContent {
                MaterialTheme {
                    TaskProgressPanel(
                        taskRegistry = dispatcher.tasks,
                        includeTerminal = false,
                    )
                }
            }
            composeRule.onNodeWithText("No background tasks").assertIsDisplayed()
            composeRule.onNodeWithText("Overall task progress").assertIsDisplayed()
            composeRule.onNodeWithText("0 active · 2 total").assertIsDisplayed()
            composeRule.onNodeWithText("1 Completed · 1 Failed").assertIsDisplayed()
            composeRule.onNodeWithText("Overall progress · 100%").assertIsDisplayed()
        } finally {
            firstOwner.close()
            secondOwner.close()
            actionRegistry.close()
        }
    }

    private fun dispatcher(registry: DefaultActionRegistry) = ActionDispatcher(
        registry = registry,
        dispatchers = ActionExecutionDispatchers(main = Dispatchers.Default),
    )

    private fun request(handler: TestHandler) = ActionExecutionRequest(
        actionId = handler.definition.id,
        taskId = ActionTaskId("task-" + handler.definition.id.value.substringAfterLast('.')),
        context = ActionContext(
            id = ActionContextId("task-panel-test-context"),
            revision = ActionRevision(1),
        ),
        source = ActionSource.PROGRAMMATIC,
    )

    private class TestHandler(
        id: String,
        title: String,
        private val execute: suspend () -> ActionResult,
        private val executeWithContext: (suspend (ActionExecutionContext) -> ActionResult)? = null,
    ) : ActionHandler {
        override val definition = ActionDefinition(
            id = ActionId(id),
            providerId = ActionProviderId("ide.test.task.provider"),
            title = title,
        )

        override suspend fun evaluate(context: ActionContext) = ActionState()

        override suspend fun execute(request: ActionExecutionRequest): ActionResult = execute()

        override suspend fun execute(
            request: ActionExecutionRequest,
            execution: ActionExecutionContext,
        ): ActionResult = executeWithContext?.invoke(execution) ?: execute()
    }
}
