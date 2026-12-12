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

/**
 * Point-in-time selection capabilities supplied by the active editor host.
 *
 * [canChangeSelection] describes the ability to move or clear the selection, not document
 * mutability. A read-only document can still expose selection operations. The host must produce
 * this snapshot from the editor identified by the supplied context on every inspection.
 */
data class EditorSelectionSnapshot(
  val editorAvailable: Boolean,
  val documentHasContent: Boolean,
  val hasSelection: Boolean,
  val entireDocumentSelected: Boolean,
  val canChangeSelection: Boolean,
) {
  init {
    require(!documentHasContent || editorAvailable) {
      "A document cannot contain editor content when no editor is available"
    }
    require(!hasSelection || editorAvailable) {
      "A selection cannot exist without an editor"
    }
    require(!entireDocumentSelected || (editorAvailable && documentHasContent && hasSelection)) {
      "Selecting the entire document requires a non-empty available document and a selection"
    }
    require(!canChangeSelection || editorAvailable) {
      "Selection cannot change without an available editor"
    }
  }

  companion object {
    val Unavailable = EditorSelectionSnapshot(
      editorAvailable = false,
      documentHasContent = false,
      hasSelection = false,
      entireDocumentSelected = false,
      canChangeSelection = false,
    )
  }
}

/**
 * Host-owned boundary for editor selection operations.
 *
 * Implementations must resolve the editor session on every call, reject closed or stale sessions,
 * and perform editor access on the host's required dispatcher. execute() must re-check current
 * editor state immediately before applying an operation; evaluate() is only a rendering hint.
 * CancellationException must propagate unchanged. Implementations must not retain UI objects
 * beyond the editor-session owner lifetime.
 */
interface EditorSelectionGateway {
  suspend fun inspect(context: ActionContext): EditorSelectionSnapshot

  suspend fun execute(
    operation: EditorSelectionOperation,
    context: ActionContext,
  ): ActionResult
}

enum class EditorSelectionOperation {
  SELECT_ALL,
  CLEAR_SELECTION,
}

/**
 * Production provider for editor selection commands.
 *
 * Definitions are immutable and shared safely. All editor-specific state and mutation are routed
 * through the injected gateway, so this provider remains Kotlin/JVM and UI-framework independent.
 */
class EditorSelectionActionProvider(
  private val gateway: EditorSelectionGateway,
) : ActionProvider {
  override val id: ActionProviderId = PROVIDER_ID

  private val handlers: List<ActionHandler> = Collections.unmodifiableList(
    listOf(
      SelectionActionHandler(
        definition = definition(
          id = SELECT_ALL_ID,
          title = "Select All",
          description = "Select all content in the active editor",
          iconKey = "system.select-all",
          order = 10,
          keywords = listOf("select", "all", "document", "text", "editor"),
        ),
        operation = EditorSelectionOperation.SELECT_ALL,
        gateway = gateway,
      ),
      SelectionActionHandler(
        definition = definition(
          id = CLEAR_SELECTION_ID,
          title = "Clear Selection",
          description = "Collapse the current editor selection",
          iconKey = "system.selection-clear",
          order = 20,
          keywords = listOf("clear", "selection", "collapse", "caret"),
        ),
        operation = EditorSelectionOperation.CLEAR_SELECTION,
        gateway = gateway,
      ),
    ),
  )

  override fun actions(): Collection<ActionHandler> = handlers

  private class SelectionActionHandler(
    override val definition: ActionDefinition,
    private val operation: EditorSelectionOperation,
    private val gateway: EditorSelectionGateway,
  ) : ActionHandler {
    override suspend fun evaluate(context: ActionContext): ActionState {
      if (context.editorSessionId == null) return unavailableState(context)

      val snapshot = gateway.inspect(context)
      if (!snapshot.editorAvailable) return unavailableState(context)

      return when (operation) {
        EditorSelectionOperation.SELECT_ALL -> {
          val enabled = snapshot.documentHasContent &&
            snapshot.canChangeSelection &&
            !snapshot.entireDocumentSelected
          ActionState(
            visible = true,
            enabled = enabled,
            checked = snapshot.entireDocumentSelected,
            disabledReason = when {
              enabled || snapshot.entireDocumentSelected -> null
              !snapshot.documentHasContent -> "The document is empty"
              !snapshot.canChangeSelection -> "The editor cannot change the selection"
              else -> null
            },
            revision = context.revision,
          )
        }

        EditorSelectionOperation.CLEAR_SELECTION -> {
          val enabled = snapshot.hasSelection && snapshot.canChangeSelection
          ActionState(
            visible = snapshot.hasSelection,
            enabled = enabled,
            disabledReason = if (snapshot.hasSelection && !enabled) {
              "The editor cannot change the selection"
            } else {
              null
            },
            revision = context.revision,
          )
        }
      }
    }

    override suspend fun execute(request: ActionExecutionRequest): ActionResult {
      if (request.actionId != definition.id) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.selection.action_mismatch",
            message = "The selection handler cannot execute '${request.actionId}'",
          ),
        )
      }
      if (request.context.editorSessionId == null) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.selection.session_missing",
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
    val PROVIDER_ID = ActionProviderId("ide.editor.selection")
    val GROUP_ID = ActionGroupId("ide.editor.selection")
    val SELECT_ALL_ID = ActionId("ide.editor.selection.select-all")
    val CLEAR_SELECTION_ID = ActionId("ide.editor.selection.clear")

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
        ActionSurface.CONTEXT_MENU,
        ActionSurface.COMMAND_PALETTE,
      ),
      presentationKind = ActionPresentationKind.MENU_ITEM,
      capabilities = ActionCapabilities(
        requiresForeground = true,
        isIdempotent = true,
      ),
    )
  }
}
