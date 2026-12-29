package com.zerostudio.idea.actions.core.feature.editor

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

/** Point-in-time history capabilities from the authoritative active editor document. */
data class EditorHistorySnapshot(
  val editorAvailable: Boolean,
  val canUndo: Boolean,
  val canRedo: Boolean,
) {
  init {
    require((canUndo || canRedo).not() || editorAvailable) {
      "Document history cannot be available without an editor session"
    }
  }

  companion object {
    val Unavailable = EditorHistorySnapshot(
      editorAvailable = false,
      canUndo = false,
      canRedo = false,
    )
  }
}

/** Host boundary for document-owned undo/redo operations. */
interface EditorHistoryGateway {
  suspend fun inspect(context: ActionContext): EditorHistorySnapshot

  suspend fun execute(
    operation: EditorHistoryOperation,
    context: ActionContext,
  ): ActionResult
}

enum class EditorHistoryOperation {
  UNDO,
  REDO,
}

/**
 * Production provider for document history navigation.
 *
 * The provider exposes no local history state and never emulates undo/redo. Every capability
 * evaluation and execution is delegated to the host gateway, which must query and mutate the
 * authoritative EditorDocument history owner.
 */
class EditorHistoryActionProvider(
  private val gateway: EditorHistoryGateway,
) : ActionProvider {
  override val id: ActionProviderId = PROVIDER_ID

  private val handlers: List<ActionHandler> = Collections.unmodifiableList(
    listOf(
      HistoryActionHandler(
        definition = definition(
          id = EditorActionIds.UNDO,
          title = "Undo",
          description = "Undo the most recent document change",
          iconKey = "system.undo",
          order = 10,
          keywords = listOf("undo", "history", "revert", "back"),
        ),
        operation = EditorHistoryOperation.UNDO,
        gateway = gateway,
      ),
      HistoryActionHandler(
        definition = definition(
          id = EditorActionIds.REDO,
          title = "Redo",
          description = "Redo the most recently undone document change",
          iconKey = "system.redo",
          order = 20,
          keywords = listOf("redo", "history", "restore", "forward"),
        ),
        operation = EditorHistoryOperation.REDO,
        gateway = gateway,
      ),
    ),
  )

  override fun actions(): Collection<ActionHandler> = handlers

  private class HistoryActionHandler(
    override val definition: ActionDefinition,
    private val operation: EditorHistoryOperation,
    private val gateway: EditorHistoryGateway,
  ) : ActionHandler {
    override suspend fun evaluate(context: ActionContext): ActionState {
      if (context.editorSessionId == null) return unavailableState(context)
      val snapshot = gateway.inspect(context)
      val available = when (operation) {
        EditorHistoryOperation.UNDO -> snapshot.canUndo
        EditorHistoryOperation.REDO -> snapshot.canRedo
      }
      return ActionState(
        visible = snapshot.editorAvailable,
        enabled = snapshot.editorAvailable && available,
        disabledReason = when {
          !snapshot.editorAvailable || available -> null
          operation == EditorHistoryOperation.UNDO -> "There is no edit to undo"
          else -> "There is no edit to redo"
        },
        revision = context.revision,
      )
    }

    override suspend fun execute(request: ActionExecutionRequest): ActionResult {
      if (request.actionId != definition.id) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.history.action_mismatch",
            message = "The history handler cannot execute '${request.actionId}'",
          ),
        )
      }
      if (request.context.editorSessionId == null) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.history.session_missing",
            message = "The editor session is no longer available",
            retryable = true,
          ),
        )
      }
      return gateway.execute(operation, request.context)
    }

    private fun unavailableState(context: ActionContext) = ActionState(
      visible = false,
      enabled = false,
      revision = context.revision,
    )
  }

  private companion object {
    val PROVIDER_ID = ActionProviderId("ide.editor.history")
    val GROUP_ID = ActionGroupId("ide.editor.history")

    fun definition(
      id: ActionId,
      title: String,
      description: String,
      iconKey: String,
      order: Int,
      keywords: List<String>,
    ) = ActionDefinition(
      id = id,
      providerId = PROVIDER_ID,
      groupId = GROUP_ID,
      title = title,
      description = description,
      icon = ActionIcon.Provider(iconKey),
      order = order,
      priority = 100,
      keywords = keywords,
      surfaces = setOf(
        ActionSurface.DROPDOWN_MENU,
        ActionSurface.CONTEXT_MENU,
        ActionSurface.COMMAND_PALETTE,
      ),
      presentationKind = ActionPresentationKind.MENU_ITEM,
      capabilities = ActionCapabilities(
        requiresForeground = true,
        isIdempotent = false,
      ),
    )
  }
}
