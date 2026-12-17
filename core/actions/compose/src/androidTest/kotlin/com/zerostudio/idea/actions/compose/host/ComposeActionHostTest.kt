package com.zerostudio.idea.actions.compose.host

import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.actions.core.state.ActionState
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class ComposeActionHostTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun resolvedActionIsDispatchedThroughRuntimeAndExplicitOwner() {
        val actionId = ActionId("test.compose.host.execute")
        val providerId = ActionProviderId("test.compose.host.provider")
        val executions = AtomicInteger()
        val executionStarted = CompletableDeferred<Unit>()
        val finishExecution = CompletableDeferred<Unit>()
        val handler = object : ActionHandler {
            override val definition = ActionDefinition(
                id = actionId,
                providerId = providerId,
                title = "Host action",
            )

            override suspend fun evaluate(context: ActionContext) = ActionState()

            override suspend fun execute(request: ActionExecutionRequest): ActionResult {
                executions.incrementAndGet()
                executionStarted.complete(Unit)
                finishExecution.await()
                return ActionResult.Success()
            }
        }

        val runtime = ActionRuntime(
            dispatchers = ActionExecutionDispatchers(main = Dispatchers.Main.immediate),
        )
        val registration = runtime.registerProvider(
            object : ActionProvider {
                override val id = providerId
                override fun actions() = listOf(handler)
            },
        )
        val owner = ActionTaskOwner("compose-action-host-test")
        val context = ActionContext(
            id = ActionContextId("compose-action-host-context"),
            revision = ActionRevision(1L),
        )
        val tree = ActionTreeDefinition(
            id = ActionTreeId("compose-action-host-tree"),
            children = listOf(
                ActionNode(
                    id = ActionNodeId("compose-action-host-node"),
                    actionId = actionId,
                ),
            ),
        )
        var dispatchResult by mutableStateOf<ActionDispatchResult?>(null)
        lateinit var retainedScope: ComposeActionHostScope

        try {
            composeRule.setContent {
                MaterialTheme {
                    ComposeActionHost(
                        runtime = runtime,
                        owner = owner,
                        context = context,
                        tree = tree,
                    ) { host ->
                        retainedScope = host
                        when (host.state) {
                            ComposeActionHostState.Loading -> Text("Resolving actions")
                            is ComposeActionHostState.Failed -> Text("Action resolution failed")
                            is ComposeActionHostState.Ready -> Button(
                                onClick = {
                                    dispatchResult = host.invoke(actionId, ActionSource.MENU)
                                },
                            ) {
                                Text("Run host action")
                            }
                        }
                    }
                }
            }

            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Run host action")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Run host action").performClick()
            composeRule.runOnIdle {
                assertTrue(dispatchResult is ActionDispatchResult.Started)
            }
            val startedTask = (dispatchResult as ActionDispatchResult.Started).task
            composeRule.waitUntil(5_000) { executionStarted.isCompleted }

            retainedScope.retry()
            val retryRaceResult = retainedScope.invoke(actionId, ActionSource.MENU)
            assertTrue(retryRaceResult is ActionDispatchResult.Rejected)

            composeRule.setContent { }
            composeRule.waitForIdle()
            val disposedHostResult = retainedScope.invoke(actionId, ActionSource.MENU)
            assertTrue(disposedHostResult is ActionDispatchResult.Rejected)

            finishExecution.complete(Unit)
            val completed = runBlocking {
                withTimeout(5_000) { startedTask.await() }
            }
            assertTrue(completed is ActionResult.Success)
            assertTrue(executions.get() == 1)
        } finally {
            owner.close()
            registration.close()
            runtime.close()
        }
    }
}
