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
 * A point-in-time capability snapshot supplied by the editor host.
 *
 * The host must derive the values from the live editor session and clipboard at inspection time.
 * In particular, [canCopy] must reflect a non-empty copyable selection, [canCut] must additionally
 * require an editable document, and [canPaste] must reflect text-compatible clipboard content and
 * an editable document. A snapshot must never be reused across editor-context revisions.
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
 * Implementations must resolve [ActionContext.editorSessionId] for every call, reject expired or
 * stale sessions, and perform editor/clipboard access on the host's required dispatcher. The
 * execution implementation must re-check the operation preconditions immediately before touching
 * the editor; evaluate() is advisory and can become stale between rendering and invocation.
 *
 * Implementations must not retain Activity, Fragment, View, or Compose objects beyond the lifetime
 * of the registered editor session. CancellationException must propagate unchanged.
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
 * Production provider for editor selection clipboard operations.
 *
 * The provider is platform-neutral. It exposes stable definitions and delegates all access to the
 * editor and Android clipboard to the injected host gateway. No mutable editor state is retained
 * in action definitions or handlers.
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
      if (context.editorSessionId == null) {
        return unavailableState(context)
      }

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
        operation == EditorTextClipboardOperation.COPY -> "There is no copyable editor selection"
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

    override suspend fun execute(request: ActionExecutionRequest): ActionResult {
      if (request.actionId != definition.id) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.clipboard.action_mismatch",
            message = "The clipboard handler cannot execute '" + request.actionId + "'",
          ),
        )
      }
      if (request.context.editorSessionId == null) {
        return ActionResult.Failure(
          ActionFailure(
            code = "editor.clipboard.session_missing",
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
