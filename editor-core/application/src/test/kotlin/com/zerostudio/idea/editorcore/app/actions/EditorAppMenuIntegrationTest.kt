package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.model.ActionTaskId
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistration
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState
import com.zerostudio.idea.editorcore.app.LeftTool
import com.zerostudio.idea.editorcore.app.RightTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            assertEquals(listOf("File", "View", "Help"), menus.map { it.title })

            val resolved = menus.associate { menu ->
                menu.title to runtime.resolveTree(menu.tree, context)
            }
            assertTrue(resolved.values.all { it.failures.isEmpty() })
            val allResolvedActions = resolved.values.flatMap { snapshot ->
                collectActions(snapshot.nodes)
            }
            assertEquals(6, allResolvedActions.size)
            assertNotNull(runtime.actionSnapshots.value[EditorAppActionIds.OPEN_FILE])
            assertNotNull(runtime.actionSnapshots.value[EditorAppActionIds.SAVE_FILE])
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
            val handler = runtime.actionSnapshots.value[EditorAppActionIds.OPEN_FILE]?.handler
            assertNotNull(handler)

            val received = async { bus.commands.first() }
            val owner = ActionTaskOwner("editor-app-menu-test-owner")
            try {
                val dispatch = runtime.dispatcher.dispatch(
                    ActionExecutionRequest(
                        actionId = EditorAppActionIds.OPEN_FILE,
                        taskId = ActionTaskId("editor-app-menu-test"),
                        context = testContext(),
                        source = ActionSource.MENU,
                    ),
                    owner = owner,
                )

                assertTrue(dispatch is ActionDispatchResult.Started)
                assertTrue((dispatch as ActionDispatchResult.Started).task.await() is ActionResult.Success)
                assertEquals(EditorAppMenuCommand.OPEN_FILE, received.await())
            } finally {
                owner.close()
            }
        } finally {
            registration?.close()
            runtime.close()
        }
    }

    @Test
    fun fileViewAndHelpCommandsUpdateIdeStateRequests() {
        val state = IdeState()

        EditorAppMenuCommand.OPEN_FILE.reduceInto(state, expanded = true)
        EditorAppMenuCommand.SAVE_FILE.reduceInto(state, expanded = true)
        assertEquals(1, state.openFileRequest)
        assertEquals(1, state.saveFileRequest)

        state.leftTool = LeftTool.COMMIT
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertEquals(LeftTool.PROJECT, state.leftTool)
        assertTrue(state.leftExpanded)

        state.rightTool = RightTool.PULL_REQUESTS
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW.reduceInto(state, expanded = true)
        assertEquals(RightTool.AI, state.rightTool)
        assertTrue(state.rightExpanded)

        EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS.reduceInto(state, expanded = true)
        assertEquals(BottomTool.ACTIONS, state.bottomTool)
        assertTrue(state.bottomExpanded)
        state.close()
    }

    @Test
    fun activityRuntimeCloseReleasesRegistrationsAndIsIdempotent() {
        val menuRuntime = EditorAppMenuRuntime("editor-app-lifecycle-test", newDispatchers())

        assertEquals(3, menuRuntime.registry.menus.value.size)
        assertEquals(6, menuRuntime.runtime.actionSnapshots.value.actions.size)
        assertTrue(!menuRuntime.runtime.isClosed)

        menuRuntime.close()
        menuRuntime.close()

        assertTrue(menuRuntime.runtime.isClosed)
        assertTrue(menuRuntime.registry.menus.value.isEmpty())
    }

    @Test
    fun closingCleanEditorTabSelectsTheNextDocument() {
        val state = IdeState()
        val first = state.current

        assertTrue(state.closeFile(first))
        assertEquals(2, state.files.size)
        assertEquals("build.gradle.kts", state.current.name)
        state.close()
    }

    @Test
    fun editorKeepsAtLeastOneTabOpen() {
        val state = IdeState()
        assertTrue(state.closeFile(state.files[0]))
        assertTrue(state.closeFile(state.files[0]))
        assertFalse(state.closeFile(state.files.single()))
        assertEquals(1, state.files.size)
        state.close()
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