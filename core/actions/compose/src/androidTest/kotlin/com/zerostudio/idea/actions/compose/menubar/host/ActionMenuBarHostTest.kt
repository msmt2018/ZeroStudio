package com.zerostudio.idea.actions.compose.menubar.host

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuDefinition
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarMenuId
import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import com.zerostudio.idea.actions.core.context.ActionContext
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
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ActionMenuBarHostTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun menuActionDispatchesThroughExistingRuntimeWithMenuSource() {
        val actionId = ActionId("test.menu.host.execute")
        val providerId = ActionProviderId("test.menu.host.provider")
        val executionCount = AtomicInteger()
        val observedSource = AtomicReference<ActionSource?>()
        val handler = object : ActionHandler {
            override val definition = ActionDefinition(
                id = actionId,
                providerId = providerId,
                title = "Run command",
            )

            override suspend fun evaluate(context: ActionContext) = ActionState()

            override suspend fun execute(request: ActionExecutionRequest): ActionResult {
                observedSource.set(request.source)
                executionCount.incrementAndGet()
                return ActionResult.Success()
            }
        }

        val runtime = ActionRuntime(
            dispatchers = ActionExecutionDispatchers(main = Dispatchers.Main.immediate),
        )
        val providerRegistration = runtime.registerProvider(
            object : ActionProvider {
                override val id = providerId
                override fun actions() = listOf(handler)
            },
        )
        val owner = ActionTaskOwner("menu-bar-host-test")
        val context = ActionContext(
            id = ActionContextId("menu-bar-host-context"),
            revision = ActionRevision(1L),
        )
        val tree = ActionTreeDefinition(
            id = ActionTreeId("menu-bar-host-tree"),
            children = listOf(
                ActionNode(
                    id = ActionNodeId("menu-bar-host-node"),
                    actionId = actionId,
                ),
            ),
        )
        val registry = DefaultActionMenuBarRegistry()
        val menuRegistration = registry.register(
            ActionMenuBarMenuDefinition(
                id = ActionMenuBarMenuId("file"),
                title = "File",
                tree = tree,
            ),
        )

        try {
            composeRule.setContent {
                MaterialTheme {
                    ActionMenuBarHost(
                        registry = registry,
                        runtime = runtime,
                        owner = owner,
                        context = context,
                    )
                }
            }

            composeRule.onNodeWithText("File").performClick()
            composeRule.waitUntil(5_000) {
                composeRule.onAllNodesWithText("Run command")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Run command").performClick()
            composeRule.waitUntil(5_000) { executionCount.get() == 1 }

            assertEquals(ActionSource.MENU, observedSource.get())
            assertEquals(1, executionCount.get())
        } finally {
            menuRegistration.close()
            registry.close()
            owner.close()
            providerRegistration.close()
            runtime.close()
        }
    }
}
