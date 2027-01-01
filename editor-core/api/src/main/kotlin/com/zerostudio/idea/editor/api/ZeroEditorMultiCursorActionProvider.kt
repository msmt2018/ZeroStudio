package com.zerostudio.idea.editor.api

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.Collections

/** Stable action identities for the future ZeroEditor multi-cursor UI. */
object ZeroEditorMultiCursorActionIds {
    val ADD_CURSOR_ABOVE = ActionId("editor.zero.multi-cursor.add-above")
    val ADD_CURSOR_BELOW = ActionId("editor.zero.multi-cursor.add-below")
    val ADD_CURSOR_AT_NEXT_OCCURRENCE = ActionId("editor.zero.multi-cursor.add-next-occurrence")
    val CLEAR_SECONDARY_CURSORS = ActionId("editor.zero.multi-cursor.clear-secondary")
    val MANAGE_CURSORS = ActionId("editor.zero.multi-cursor.manage")
}

/**
 * Actions Core provider for multi-cursor commands.
 *
 * The provider is deliberately independent of an Editor View and can be registered by the IDE
 * host in its shared ActionRegistry. Actions remain visible but disabled until the complete Sora
 * secondary-cursor pipeline is implemented; this prevents UI from advertising fake functionality.
 */
class ZeroEditorMultiCursorActionProvider : ActionProvider {

    override val id: ActionProviderId = PROVIDER_ID

    private val handlers: List<ActionHandler> = Collections.unmodifiableList(
        listOf(
            handler(ZeroEditorMultiCursorActionIds.ADD_CURSOR_ABOVE, "Add Cursor Above", 10),
            handler(ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW, "Add Cursor Below", 20),
            handler(
                ZeroEditorMultiCursorActionIds.ADD_CURSOR_AT_NEXT_OCCURRENCE,
                "Add Cursor at Next Occurrence",
                30,
            ),
            handler(
                ZeroEditorMultiCursorActionIds.CLEAR_SECONDARY_CURSORS,
                "Clear Secondary Cursors",
                40,
            ),
            handler(ZeroEditorMultiCursorActionIds.MANAGE_CURSORS, "Manage Cursors", 50),
        ),
    )

    override fun actions(): Collection<ActionHandler> = handlers

    private fun handler(id: ActionId, title: String, order: Int): ActionHandler =
        object : ActionHandler {
            override val definition = ActionDefinition(
                id = id,
                providerId = PROVIDER_ID,
                groupId = GROUP_ID,
                title = title,
                description = "Multi-cursor editing is not available until Sora cursor, input and rendering integration is complete",
                order = order,
                priority = 50,
                keywords = listOf("cursor", "caret", "multi-cursor", "selection", title),
                surfaces = setOf(
                    ActionSurface.CONTEXT_MENU,
                    ActionSurface.SELECTION_TOOLBAR,
                    ActionSurface.COMMAND_PALETTE,
                ),
                presentationKind = ActionPresentationKind.MENU_ITEM,
            )

            override suspend fun evaluate(context: ActionContext): ActionState = ActionState(
                visible = true,
                enabled = false,
                disabledReason = UNAVAILABLE_REASON,
                revision = context.revision,
            )

            override suspend fun execute(request: ActionExecutionRequest): ActionResult =
                ActionResult.Failure(
                    ActionFailure(
                        code = "editor.multi_cursor.unavailable",
                        message = UNAVAILABLE_REASON,
                    ),
                )
        }

    private companion object {
        val PROVIDER_ID = ActionProviderId("editor.zero.multi-cursor")
        val GROUP_ID = ActionGroupId("editor.zero.multi-cursor")
        const val UNAVAILABLE_REASON =
            "Multi-cursor editing is not enabled in the current Sora integration"
    }
}
