package com.zerostudio.idea.actions.core.feature.editor

import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionRequest
import com.zerostudio.idea.actions.core.handler.ActionHandler
import com.zerostudio.idea.actions.core.model.ActionCapabilities
import com.zerostudio.idea.actions.core.model.ActionDefinition
import com.zerostudio.idea.actions.core.model.ActionGroupId
import com.zerostudio.idea.actions.core.model.ActionIcon
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionProviderId
import com.zerostudio.idea.actions.core.model.ActionSurface
import com.zerostudio.idea.actions.core.model.ActionPresentationKind
import com.zerostudio.idea.actions.core.provider.ActionProvider
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.state.ActionState
import java.util.Collections

/**
 * The editor-facing capability snapshot used to resolve clipboard action availability.
 *
 * The host must derive this snapshot from the current editor session and clipboard state. It must
 * not cache it across context revisions. A missing editor is represented explicitly so callers
 * never have to infer availability from an absent or stale UI reference.
 */
data class EditorTextClipboardSnapshot(
  val editorAvailable: Boolean,
  val editable: Boolean,
  val canCopy: Boolean,
  val canCut: Boolean,
  val canPaste: Boolean,
) {
  init {
    require(!editable || editorAvailable) {
      "An editor cannot be editable when no editor session is available"
    }
    require(!canCopy || editorAvailable) {
      "Copy cannot be available without an editor session"
    }
    require(!canCut || (editorAvailable && editable)) {
      "Cut requires an available editable editor session"
    }
    require(!canPaste || (editorAvailable && editable)) {
      "Paste requires an available editable editor session"
    }
  }

  companion object {
    val Unavailable = EditorTextClipboardSnapshot(
      editorAvailable = false,
      editable = false,
      canCopy = false,
      canCut = false,
      canPaste = false,
    )
  }
}

/**
 * Host-owned boundary for editor and system-clipboard operations.
 *
 * Implementations resolve the editor by [ActionContext.editorSessionId] (and verify the context
 * revision) at the point of use. They must confine editor mutations and Android clipboard access
 * to the appropriate host dispatcher, must not retain an Activity/Fragment/View in this provider,
 * and must re-check the operation preconditions atomically before mutating the document.
 *
 * A host should return [EditorTextClipboardSnapshot.Unavailable] for an expired editor session.
 * Execution must return a typed result and propagate coroutine cancellation.
 */
interface EditorTextClipboardGateway {
  suspend fun inspect(context: ActionContext): EditorTextClipboardSnapshot

  suspend fun execute(
    operation: EditorTextClipboardOperation,
    context: ActionContext,
  ): ActionResult
}

enum class EditorTextClipboardOperation {
  COPY,
  CUT,
  PASTE,
}

/**
 * Production provider for the editor selection clipboard actions.
 *
 * This provider contains no Android UI types. The injected gateway is the only host boundary;
 * ActionDefinitions remain immutable and all per-editor state is resolved from ActionContext.
 */
class EditorTextClipboardActionProvider(
  private val gateway: EditorTextClipboardGateway,
) : ActionProvider {
  override val id: ActionProviderId = PROVIDER_ID

  private val handlers: List<ActionHandler> = Collections.unmodifiableList(
    listOf(
      ClipboardActionHandler(
        definition = definition(
          id = COPY_ID,
          title = "Copy",
          iconKey = "system.content-copy",
          order = 10,
          keywords = listOf("copy", "clipboard", "selection"),
          capabilities = ActionCapabilities(
            requiresForeground = true,
            isIdempotent = true,
          ),
        ),
        operation = EditorTextClipboardOperation.COPY,
        gateway = gateway,
      ),
      ClipboardActionHandler(
        definition = definition(
          id = CUT_ID,
          title = "Cut",
          iconKey = "system.content-cut",
          order = 20,
          keywords = listOf("cut", "clipboard", "selection", "remove"),
          capabilities = ActionCapabilities(
            requiresForeground = true,
            supportsUndo = true,
          ),
        ),
        operation = EditorTextClipboardOperation.CUT,
        gateway = gateway,
      ),
      ClipboardActionHandler(
        definition = definition(
          id = PASTE_ID,
          title = "Paste",
          iconKey = "system.content-paste",
          order = 30,
          keywords = listOf("paste", "clipboard", "insert"),
          capabilities = ActionCapabilities(requiresForeground = true),
        ),
        operation = EditorTextClipboardOperation.PASTE,
        gateway = gateway,
      ),
    ),
  )

  override fun actions(): Collection<ActionHandler> = handlers

  private class ClipboardActionHandler(
    override val definition: ActionDefinition,
    private val operation: EditorTextClipboardOperation,
    private val gateway: EditorTextClipboardGateway,
  ) : ActionHandler {
    override suspend fun evaluate(context: ActionContext): ActionState {
      val snapshot = gateway.inspect(context)
      val visible = when (operation) {
        EditorTextClipboardOperation.COPY -> snapshot.editorAvailable
        EditorTextClipboardOperation.CUT,
        EditorTextClipboardOperation.PASTE -> snapshot.editorAvailable && snapshot.editable
      }
      val enabled = visible && when (operation) {
        EditorTextClipboardOperation.COPY -> snapshot.canCopy
        EditorTextClipboardOperation.CUT -> snapshot.canCut
        EditorTextClipboardOperation.PASTE -> snapshot.canPaste
      }
      val disabledReason = when {
        !visible -> null
        enabled -> null
        operation == EditorTextClipboardOperation.COPY -> "There is no copyable editor content"
        operation == EditorTextClipboardOperation.CUT -> "The current selection cannot be cut"
        else -> "The clipboard does not contain pasteable text"
      }
      return ActionState(
        visible = visible,
        enabled = enabled,
        disabledReason = disabledReason,
        revision = context.revision,
      )
    }

    override suspend fun execute(request: ActionExecutionRequest): ActionResult =
      gateway.execute(operation, request.context)
  }

  private companion object {
    val PROVIDER_ID = ActionProviderId("ide.editor.text.clipboard")
    val GROUP_ID = ActionGroupId("ide.editor.text.clipboard")
    val COPY_ID = ActionId("ide.editor.code.text.copy")
    val CUT_ID = ActionId("ide.editor.code.text.cut")
    val PASTE_ID = ActionId("ide.editor.code.text.paste")

    fun definition(
      id: ActionId,
      title: String,
      iconKey: String,
      order: Int,
      keywords: List<String>,
      capabilities: ActionCapabilities,
    ) = ActionDefinition(
      id = id,
      providerId = PROVIDER_ID,
      groupId = GROUP_ID,
      title = title,
      description = "$title text using the system clipboard",
      icon = ActionIcon.Provider(iconKey),
      order = order,
      priority = 100,
      keywords = keywords,
      surfaces = setOf(
        ActionSurface.SELECTION_TOOLBAR,
        ActionSurface.CONTEXT_MENU,
        ActionSurface.COMMAND_PALETTE,
      ),
      presentationKind = ActionPresentationKind.MENU_ITEM,
      capabilities = capabilities,
    )
  }
}
