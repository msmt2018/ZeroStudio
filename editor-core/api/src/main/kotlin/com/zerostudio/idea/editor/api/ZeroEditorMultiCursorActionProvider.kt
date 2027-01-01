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

/** Stable action identities for ZeroEditor multi-cursor operations. */
object ZeroEditorMultiCursorActionIds {
    val ADD_CURSOR_ABOVE = ActionId("editor.zero.multi-cursor.add-above")
    val ADD_CURSOR_BELOW = ActionId("editor.zero.multi-cursor.add-below")
    val ADD_CURSOR_AT_NEXT_OCCURRENCE = ActionId("editor.zero.multi-cursor.add-next-occurrence")
    val CLEAR_SECONDARY_CURSORS = ActionId("editor.zero.multi-cursor.clear-secondary")
    val MANAGE_CURSORS = ActionId("editor.zero.multi-cursor.manage")
}

/** Point-in-time capabilities supplied by the active editor-session owner. */
data class ZeroEditorMultiCursorActionSnapshot(
    val editorAvailable: Boolean,
    val multiCursorEnabled: Boolean,
    val canAddAbove: Boolean,
    val canAddBelow: Boolean,
    val canAddNextOccurrence: Boolean,
    val hasSecondaryCursors: Boolean,
    val canManageCursors: Boolean,
) {
    init {
        require(
            !multiCursorEnabled || editorAvailable,
        ) { "Multi-cursor cannot be enabled without an active editor" }
        require(
            (!canAddAbove && !canAddBelow && !canAddNextOccurrence && !hasSecondaryCursors && !canManageCursors) ||
                (editorAvailable && multiCursorEnabled),
        ) { "Multi-cursor capabilities require an enabled active editor" }
    }

    companion object {
        val Unavailable = ZeroEditorMultiCursorActionSnapshot(
            editorAvailable = false,
            multiCursorEnabled = false,
            canAddAbove = false,
            canAddBelow = false,
            canAddNextOccurrence = false,
            hasSecondaryCursors = false,
            canManageCursors = false,
        )
    }
}

enum class ZeroEditorMultiCursorOperation {
    ADD_ABOVE,
    ADD_BELOW,
    ADD_NEXT_OCCURRENCE,
    CLEAR_SECONDARY,
    MANAGE,
}

/**
 * Host boundary for multi-cursor actions. Implementations resolve the editor session from the
 * immutable ActionContext on every call, perform editor access on its required dispatcher, and
 * re-check capability immediately before mutation. No Activity, View or editor instance is stored
 * in the action provider. CancellationException must propagate unchanged.
 */
interface ZeroEditorMultiCursorActionGateway {
    suspend fun inspect(context: ActionContext): ZeroEditorMultiCursorActionSnapshot

    suspend fun execute(
        operation: ZeroEditorMultiCursorOperation,
        context: ActionContext,
    ): ActionResult
}

/** Shared Actions Core provider for editor-local cursor operations. */
class ZeroEditorMultiCursorActionProvider(
    private val gateway: ZeroEditorMultiCursorActionGateway,
) : ActionProvider {

    override val id: ActionProviderId = PROVIDER_ID

    private val handlers: List<ActionHandler> = Collections.unmodifiableList(
        listOf(
            handler(ZeroEditorMultiCursorActionIds.ADD_CURSOR_ABOVE, "Add Cursor Above", 10,
                ZeroEditorMultiCursorOperation.ADD_ABOVE),
            handler(ZeroEditorMultiCursorActionIds.ADD_CURSOR_BELOW, "Add Cursor Below", 20,
                ZeroEditorMultiCursorOperation.ADD_BELOW),
            handler(ZeroEditorMultiCursorActionIds.ADD_CURSOR_AT_NEXT_OCCURRENCE,
                "Add Cursor at Next Occurrence", 30, ZeroEditorMultiCursorOperation.ADD_NEXT_OCCURRENCE),
            handler(ZeroEditorMultiCursorActionIds.CLEAR_SECONDARY_CURSORS,
                "Clear Secondary Cursors", 40, ZeroEditorMultiCursorOperation.CLEAR_SECONDARY),
            handler(ZeroEditorMultiCursorActionIds.MANAGE_CURSORS, "Manage Cursors", 50,
                ZeroEditorMultiCursorOperation.MANAGE),
        ),
    )

    override fun actions(): Collection<ActionHandler> = handlers

    private fun handler(
        id: ActionId,
        title: String,
        order: Int,
        operation: ZeroEditorMultiCursorOperation,
    ): ActionHandler = object : ActionHandler {
        override val definition = ActionDefinition(
            id = id,
            providerId = PROVIDER_ID,
            groupId = GROUP_ID,
            title = title,
            description = "Manage secondary Sora cursors in the active ZeroEditor document",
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

        override suspend fun evaluate(context: ActionContext): ActionState {
            if (context.editorSessionId == null) return unavailable(context)
            val snapshot = gateway.inspect(context)
            if (!snapshot.editorAvailable || !snapshot.multiCursorEnabled) return unavailable(context)
            val enabled = when (operation) {
                ZeroEditorMultiCursorOperation.ADD_ABOVE -> snapshot.canAddAbove
                ZeroEditorMultiCursorOperation.ADD_BELOW -> snapshot.canAddBelow
                ZeroEditorMultiCursorOperation.ADD_NEXT_OCCURRENCE -> snapshot.canAddNextOccurrence
                ZeroEditorMultiCursorOperation.CLEAR_SECONDARY -> snapshot.hasSecondaryCursors
                ZeroEditorMultiCursorOperation.MANAGE -> snapshot.canManageCursors
            }
            return ActionState(
                visible = operation != ZeroEditorMultiCursorOperation.CLEAR_SECONDARY || snapshot.hasSecondaryCursors,
                enabled = enabled,
                disabledReason = if (enabled) null else disabledReason(operation),
                revision = context.revision,
            )
        }

        override suspend fun execute(request: ActionExecutionRequest): ActionResult {
            if (request.actionId != definition.id) {
                return ActionResult.Failure(
                    ActionFailure(
                        code = "editor.multi_cursor.action_mismatch",
                        message = "The multi-cursor handler cannot execute '${request.actionId}'",
                    ),
                )
            }
            if (request.context.editorSessionId == null) {
                return ActionResult.Failure(
                    ActionFailure(
                        code = "editor.multi_cursor.session_missing",
                        message = "The editor session is no longer available",
                        retryable = true,
                    ),
                )
            }
            return gateway.execute(operation, request.context)
        }
    }

    private fun unavailable(context: ActionContext) = ActionState(
        visible = false,
        enabled = false,
        revision = context.revision,
    )

    private fun disabledReason(operation: ZeroEditorMultiCursorOperation): String = when (operation) {
        ZeroEditorMultiCursorOperation.ADD_ABOVE -> "Cannot add a cursor above the active line"
        ZeroEditorMultiCursorOperation.ADD_BELOW -> "Cannot add a cursor below the active line"
        ZeroEditorMultiCursorOperation.ADD_NEXT_OCCURRENCE -> "No further matching occurrence is available"
        ZeroEditorMultiCursorOperation.CLEAR_SECONDARY -> "There are no secondary cursors to clear"
        ZeroEditorMultiCursorOperation.MANAGE -> "Cursor management is unavailable"
    }

    private companion object {
        val PROVIDER_ID = ActionProviderId("editor.zero.multi-cursor")
        val GROUP_ID = ActionGroupId("editor.zero.multi-cursor")
    }
}
