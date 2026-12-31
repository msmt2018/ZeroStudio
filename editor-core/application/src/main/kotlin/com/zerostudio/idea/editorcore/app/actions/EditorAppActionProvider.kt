package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionCapabilities
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionIcon
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.Collections

object EditorAppActionIds {
    val OPEN_FILE = ActionId("ide.editor.app.open-file")
    val SAVE_FILE = ActionId("ide.editor.app.save-file")
    val TOGGLE_PROJECT_TOOL_WINDOW = ActionId("ide.editor.app.toggle-project-tool-window")
    val TOGGLE_AI_TOOL_WINDOW = ActionId("ide.editor.app.toggle-ai-tool-window")
    val TOGGLE_BOTTOM_TOOL_WINDOW = ActionId("ide.editor.app.toggle-bottom-tool-window")
    val RUN_PIECE_TREE_BENCHMARK = ActionId("ide.editor.app.run-piece-tree-benchmark")
    val SHOW_ACTION_RUNTIME_STATUS = ActionId("ide.editor.app.show-action-runtime-status")
}

class EditorAppActionProvider(
    private val commandBus: EditorAppMenuCommandBus,
) : ActionProvider {
    override val id: ActionProviderId = PROVIDER_ID

    private val handlers: List<ActionHandler> = Collections.unmodifiableList(
        listOf(
            commandHandler(
                id = EditorAppActionIds.OPEN_FILE,
                title = "Open File...",
                description = "Open a local or SAF text file into ZeroCodeEditor",
                icon = "system.open",
                order = 10,
                command = EditorAppMenuCommand.OPEN_FILE,
            ),
            commandHandler(
                id = EditorAppActionIds.SAVE_FILE,
                title = "Save",
                description = "Save the active document through DocumentSaveCoordinator",
                icon = "system.save",
                order = 20,
                command = EditorAppMenuCommand.SAVE_FILE,
            ),
            commandHandler(
                id = EditorAppActionIds.TOGGLE_PROJECT_TOOL_WINDOW,
                title = "Toggle Project Tool Window",
                description = "Show or hide the project tool window",
                icon = "system.project",
                order = 10,
                command = EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW,
            ),
            commandHandler(
                id = EditorAppActionIds.TOGGLE_AI_TOOL_WINDOW,
                title = "Toggle AI Tool Window",
                description = "Show or hide the AI tool window",
                icon = "system.ai",
                order = 20,
                command = EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW,
            ),
            commandHandler(
                id = EditorAppActionIds.TOGGLE_BOTTOM_TOOL_WINDOW,
                title = "Toggle Bottom Tool Window",
                description = "Show or hide the bottom tool window",
                icon = "system.tool-window",
                order = 30,
                command = EditorAppMenuCommand.TOGGLE_BOTTOM_TOOL_WINDOW,
            ),
            commandHandler(
                id = EditorAppActionIds.RUN_PIECE_TREE_BENCHMARK,
                title = "Run Physical Piece Tree Benchmark (16/50/100 MiB)",
                description = "Run real physical file I/O and Piece Tree validation at 16, 50 and 100 MiB",
                icon = "system.run",
                order = 10,
                command = EditorAppMenuCommand.RUN_PIECE_TREE_BENCHMARK,
            ),
            commandHandler(
                id = EditorAppActionIds.SHOW_ACTION_RUNTIME_STATUS,
                title = "Show Action Runtime Status",
                description = "Open the Action Runtime demonstration panel",
                icon = "system.info",
                order = 10,
                command = EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS,
            ),
        ),
    )

    override fun actions(): Collection<ActionHandler> = handlers

    private fun commandHandler(
        id: ActionId,
        title: String,
        description: String,
        icon: String,
        order: Int,
        command: EditorAppMenuCommand,
    ): ActionHandler = object : ActionHandler {
        override val definition = ActionDefinition(
            id = id,
            providerId = PROVIDER_ID,
            groupId = GROUP_ID,
            title = title,
            description = description,
            icon = ActionIcon.Provider(icon),
            order = order,
            priority = 100,
            keywords = listOf(title, description, "editor", "menu", "action"),
            surfaces = setOf(
                ActionSurface.DROPDOWN_MENU,
                ActionSurface.COMMAND_PALETTE,
            ),
            presentationKind = ActionPresentationKind.MENU_ITEM,
            capabilities = ActionCapabilities(
                requiresForeground = true,
                isIdempotent = command == EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS,
            ),
        )

        override suspend fun evaluate(context: ActionContext): ActionState =
            ActionState(
                visible = true,
                enabled = true,
                revision = context.revision,
            )

        override suspend fun execute(request: ActionExecutionRequest): ActionResult {
            if (request.actionId != definition.id) {
                return ActionResult.Failure(
                    ActionFailure(
                        code = "editor.app.action_mismatch",
                        message = "This handler cannot execute '${request.actionId}'",
                    ),
                )
            }
            return if (commandBus.publish(command)) {
                ActionResult.Success()
            } else {
                ActionResult.Failure(
                    ActionFailure(
                        code = "editor.app.command_queue_unavailable",
                        message = "The Editor App command queue is unavailable",
                        retryable = true,
                    ),
                )
            }
        }
    }

    private companion object {
        val PROVIDER_ID = ActionProviderId("ide.editor.app.menu")
        val GROUP_ID = ActionGroupId("ide.editor.app.menu")
    }
}