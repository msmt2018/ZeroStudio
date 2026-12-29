package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState
import com.zerostudio.idea.editorcore.app.LeftTool
import com.zerostudio.idea.editorcore.app.RightTool
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistration
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.result.ActionResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EditorAppMenuIntegrationTest {
    @Test
    fun registeredMenusResolveOnlyRegisteredEditorAppActions() = runBlocking {
        val bus = EditorAppMenuCommandBus()
        val runtime = newRuntime()
        val registry = DefaultActionMenuBarRegistry()
        var actionRegistration: ActionProviderRegistration? = null
        var menuRegistration: AutoCloseable? = null
        try {
            actionRegistration = runtime.registerProvider(EditorAppActionProvider(bus))
            menuRegistration = EditorAppMenuBarProvider.register(registry)

            val context = testContext()
            val menus = registry.menus.value
            assertEquals(listOf("View", "Run", "Help"), menus.map { it.title })

            val resolved = menus.associate { menu ->
                menu.title to runtime.resolveTree(menu.tree, context)
            }
            assertTrue(resolved.values.all { it.failures.isEmpty() })
            val allResolvedActions = resolved.values.flatMap { snapshot ->
                collectActions(snapshot.nodes)
            }
            assertEquals(5, allResolvedActions.size)
            val viewActions = resolved.getValue("View").nodes
                .filterIsInstance<com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Group>()
                .flatMap { it.children }
                .filterIsInstance<com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Action>()

            assertEquals(3, viewActions.size)
            assertTrue(viewActions.all { it.state.visible && it.state.enabled })
            assertNotNull(runtime.actionSnapshots.value[EditorAppActionIds.RUN_PIECE_TREE_BENCHMARK])
        } finally {
            menuRegistration?.close()
            actionRegistration?.close()
            registry.close()
            runtime.close()
        }
    }

    @Test
    fun menuInvocationPublishesTheCorrespondingHostCommand() = runBlocking {
        val bus = EditorAppMenuCommandBus()
        val runtime = newRuntime()
        var registration: ActionProviderRegistration? = null
        try {
            registration = runtime.registerProvider(EditorAppActionProvider(bus))
            val handler = runtime.actionSnapshots.value[
                EditorAppActionIds.TOGGLE_PROJECT_TOOL_WINDOW
            ]?.handler
            assertNotNull(handler)

            val received = async { bus.commands.first() }
            val owner = ActionTaskOwner("editor-app-menu-test-owner")
            try {
                val dispatch = runtime.dispatcher.dispatch(
                    ActionExecutionRequest(
                        actionId = EditorAppActionIds.TOGGLE_PROJECT_TOOL_WINDOW,
                        taskId = ActionTaskId("editor-app-menu-test"),
                        context = testContext(),
                        source = ActionSource.MENU,
                    ),
                    owner = owner,
                )

                assertTrue(dispatch is ActionDispatchResult.Started)
                assertTrue((dispatch as ActionDispatchResult.Started).task.await() is ActionResult.Success)
                assertEquals(EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW, received.await())
            } finally {
                owner.close()
            }
        } finally {
            registration?.close()
            runtime.close()
        }
    }

    @Test
    fun viewCommandsSelectRequestedToolBeforeOpeningAndToggleWhenAlreadySelected() {
        val state = IdeState()

        state.leftTool = LeftTool.COMMIT
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertEquals(LeftTool.PROJECT, state.leftTool)
        assertTrue(state.leftExpanded)
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertTrue(!state.leftExpanded)

        state.rightTool = RightTool.PULL_REQUESTS
        state.rightExpanded = true
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertEquals(RightTool.AI, state.rightTool)
        assertTrue(state.rightExpanded)
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertTrue(!state.rightExpanded)

        EditorAppMenuCommand.TOGGLE_BOTTOM_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertTrue(state.bottomExpanded)

        state.leftTool = LeftTool.BRANCHES
        state.rightTool = RightTool.PIPELINES
        state.rightOpen = true
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW.reduceInto(state, expanded = false)
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW.reduceInto(state, expanded = false)
        assertEquals(LeftTool.PROJECT, state.leftTool)
        assertEquals(RightTool.AI, state.rightTool)
        assertTrue(state.leftOpen)
        assertTrue(state.rightOpen)
    }

    @Test
    fun runAndHelpCommandsSelectTheirDemoPanels() {
        val state = IdeState()

        EditorAppMenuCommand.RUN_PIECE_TREE_BENCHMARK.reduceInto(state, expanded = true)
        assertEquals(BottomTool.ENGINE, state.bottomTool)
        assertTrue(state.bottomExpanded)
        assertEquals(1, state.engineRunRequest)

        EditorAppMenuCommand.RUN_PIECE_TREE_BENCHMARK.reduceInto(state, expanded = true)
        assertEquals(2, state.engineRunRequest)

        EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS.reduceInto(state, expanded = true)
        assertEquals(BottomTool.ACTIONS, state.bottomTool)
        assertTrue(state.bottomExpanded)
    }

    @Test
    fun activityRuntimeCloseReleasesRegistrationsAndIsIdempotent() {
        val menuRuntime = EditorAppMenuRuntime("editor-app-lifecycle-test", newDispatchers())

        assertEquals(3, menuRuntime.registry.menus.value.size)
        assertEquals(5, menuRuntime.runtime.actionSnapshots.value.actions.size)
        assertTrue(!menuRuntime.runtime.isClosed)

        menuRuntime.close()
        menuRuntime.close()

        assertTrue(menuRuntime.runtime.isClosed)
        assertTrue(menuRuntime.registry.menus.value.isEmpty())
        assertTrue(
            !menuRuntime.commandBus.publish(
                EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS,
            ),
        )
    }
    private fun collectActions(
        nodes: List<com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode>,
    ): List<com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Action> =
        nodes.flatMap { node ->
            when (node) {
                is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Action -> listOf(node)
                is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Group -> collectActions(node.children)
                is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Submenu -> collectActions(node.children)
                is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Header,
                is com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode.Separator -> emptyList()
            }
        }

    private fun newRuntime(): ActionRuntime = ActionRuntime(dispatchers = newDispatchers())

    private fun newDispatchers() = ActionExecutionDispatchers(
        main = Dispatchers.Unconfined,
        cpu = Dispatchers.Unconfined,
        io = Dispatchers.Unconfined,
        inherit = Dispatchers.Unconfined,
    )

    private fun testContext() = ActionContext(
        id = ActionContextId("editor-app.menu.test"),
        revision = ActionRevision.ZERO,
        windowId = "editor-app-test-window",
    )
}
