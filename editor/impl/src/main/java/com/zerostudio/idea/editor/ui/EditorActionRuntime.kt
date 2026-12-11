/*
 * This file is part of ZeroStudio.
 *
 * ZeroStudio is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package com.zerostudio.idea.editor.ui

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Looper
import io.github.rosemoe.sora.event.ContentChangeEvent
import io.github.rosemoe.sora.event.SelectionChangeEvent
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
import com.zerostudio.idea.actions.compose.ActionInvoker
import com.zerostudio.idea.actions.core.execution.ActionConcurrencyPolicy
import com.zerostudio.idea.actions.core.execution.ActionDispatchResult
import com.zerostudio.idea.actions.core.execution.ActionExecutionPolicy
import com.zerostudio.idea.actions.core.execution.ActionSource
import com.zerostudio.idea.actions.core.model.ActionId
import com.zerostudio.idea.actions.core.model.ActionNodeId
import com.zerostudio.idea.actions.core.model.ActionTreeId
import com.zerostudio.idea.actions.core.tree.ActionNode
import com.zerostudio.idea.actions.core.tree.ActionTreeDefinition
import com.zerostudio.idea.actions.core.tree.ActionTreeResolver
import com.zerostudio.idea.actions.core.tree.ActionTreeSnapshot
import com.zerostudio.idea.actions.core.tree.ResolvedActionTreeNode
import com.zerostudio.idea.actions.core.execution.ActionDispatcher
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistry
import com.zerostudio.idea.actions.core.registry.DefaultActionRegistry
import com.zerostudio.idea.actions.core.result.ActionFailure
import com.zerostudio.idea.actions.core.result.ActionResult
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import com.zerostudio.idea.actions.core.task.ActionTaskRegistry
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardActionProvider
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardGateway
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardOperation
import com.zerostudio.idea.actions.core.feature.editor.EditorTextClipboardSnapshot
import java.lang.ref.WeakReference
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Editor-scoped owner for the unified action runtime.
 *
 * The runtime owns its registry, provider registration, dispatcher and task owner for exactly one
 * editor session. It keeps only a weak reference to the view; callers receive immutable
 * ActionContext values and must not pass Android or editor objects through the Core contracts.
 */
class EditorActionRuntime internal constructor(editor: IDEEditor) : AutoCloseable {
  val sessionId: String = UUID.randomUUID().toString()
  val registry = DefaultActionRegistry()
  private val taskRegistry = ActionTaskRegistry()
  private val providerRegistry = ActionProviderRegistry(registry, taskRegistry)
  val dispatcher = ActionDispatcher(
    registry = registry,
    dispatchers = ActionExecutionDispatchers(main = Dispatchers.Main.immediate),
    taskRegistry = taskRegistry,
  )
  val taskOwner = ActionTaskOwner(
    ownerId = "editor:$sessionId",
    dispatcher = Dispatchers.Main.immediate,
  )

  private val editorReference = WeakReference(editor)
  private val revision = AtomicLong(0L)
  private val closed = AtomicBoolean(false)
  private val runtimeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var refreshJob: Job? = null
  private val mutableClipboardActions = MutableStateFlow<ActionTreeSnapshot?>(null)
  val clipboardActions: StateFlow<ActionTreeSnapshot?> = mutableClipboardActions.asStateFlow()
  private val treeResolver = ActionTreeResolver()
  private val clipboardActionTree = ActionTreeDefinition(
    id = ActionTreeId("ide.editor.clipboard.selection"),
    children = listOf(
      ActionNode(ActionNodeId("clipboard.copy"), ActionId("ide.editor.code.text.copy"), order = 10),
      ActionNode(ActionNodeId("clipboard.cut"), ActionId("ide.editor.code.text.cut"), order = 20),
      ActionNode(ActionNodeId("clipboard.paste"), ActionId("ide.editor.code.text.paste"), order = 30),
    ),
  )
  private val providerRegistration = providerRegistry.register(
    EditorTextClipboardActionProvider(
      EditorSessionClipboardGateway(sessionId, editorReference),
    ),
  )
  private val clipboardManager =
    (editor.context.applicationContext ?: editor.context)
      .getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
  private val clipboardListener = ClipboardManager.OnPrimaryClipChangedListener {
    refreshClipboardActions()
  }
  private val selectionSubscription =
    editor.subscribeEvent(SelectionChangeEvent::class.java) { _, _ ->
      refreshClipboardActions()
    }
  private val contentSubscription =
    editor.subscribeEvent(ContentChangeEvent::class.java) { _, _ ->
      refreshClipboardActions()
    }

  init {
    clipboardManager?.addPrimaryClipChangedListener(clipboardListener)
    refreshClipboardActions()
  }

  /**
   * Dispatcher-facing invoker for this editor session. Clipboard operations are short host
   * mutations and therefore execute on Main; duplicate taps for the same action/context are
   * dropped while the first operation is active.
   */
  val invoker = ActionInvoker(
    dispatcher = dispatcher,
    owner = taskOwner,
    context = ::createContext,
    executionPolicy = { ActionExecutionPolicy.Main },
    concurrencyPolicy = { ActionConcurrencyPolicy.DROP },
  )

  /**
   * Resolves the registered clipboard actions for a fresh editor selection snapshot.
   *
   * The editor state and registry snapshot are captured together on Main. Handler evaluation is
   * delegated to ActionTreeResolver, while the host gateway independently returns to Main for all
   * live editor and clipboard reads. A new revision is allocated for every resolution request.
   */
  suspend fun resolveClipboardActions(): ActionTreeSnapshot {
    val (context, registrySnapshot) = withContext(Dispatchers.Main.immediate) {
      check(!closed.get()) { "Editor action runtime is closed" }
      createContext() to registry.snapshots.value
    }
    return treeResolver.resolve(
      definition = clipboardActionTree,
      context = context,
      registry = registrySnapshot,
    )
  }

  /**
   * Invokes an action from a resolved snapshot only while its exact definition is still registered.
   * The dispatcher re-evaluates live state immediately before execution, so stale enabled state
   * from the rendered snapshot is never trusted.
   */
  fun invoke(
    action: ResolvedActionTreeNode.Action,
    source: ActionSource = ActionSource.TOOLBAR,
  ): ActionDispatchResult {
    check(!closed.get()) { "Editor action runtime is closed" }
    val current = registry.find(action.definition.id)
      ?: return ActionDispatchResult.Rejected("The action is no longer registered")
    if (current.definition != action.definition) {
      return ActionDispatchResult.Rejected("The action definition changed after the surface was resolved")
    }
    return invoker.invoke(action.definition, source)
  }

  /**
   * Creates a fresh point-in-time context. Revisions are monotonically increasing within this
   * session, so any resolver cache keyed by context revision is invalidated for every fresh read.
   * This method is deliberately main-thread-only because selection and file state belong to Sora.
   */
  fun createContext(): ActionContext {
    checkMainThread()
    check(!closed.get()) { "Editor action runtime is closed" }
    val editor = requireNotNull(editorReference.get()) { "Editor session is no longer available" }
    check(!editor.isReleased) { "Editor session is no longer available" }
    val cursor = editor.cursor
    val nextRevision = revision.updateAndGet { current -> Math.incrementExact(current) }
    return ActionContext(
      id = ActionContextId("editor:$sessionId"),
      revision = ActionRevision(nextRevision),
      editorSessionId = sessionId,
      currentFileUri = editor.file?.toURI(),
      selection = ActionSelectionSnapshot(
        startOffset = cursor.left,
        endOffset = cursor.right,
      ),
    )
  }

  /**
   * Schedules a fresh immutable snapshot after editor selection, clipboard or attachment changes.
   * All refresh-job ownership is serialized on Main; a newer request cancels an older resolution
   * so obsolete snapshots cannot overwrite state for a newer selection.
   */
  fun refreshClipboardActions() {
    if (closed.get()) return
    runtimeScope.launch {
      refreshJob?.cancel()
      refreshJob = launch {
        mutableClipboardActions.value = resolveClipboardActions()
      }
    }
  }

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
    selectionSubscription.unsubscribe()
    contentSubscription.unsubscribe()
    clipboardManager?.removePrimaryClipChangedListener(clipboardListener)
    refreshJob?.cancel()
    runtimeScope.cancel()
    mutableClipboardActions.value = null
    treeResolver.clearCache()
    providerRegistration.close()
    providerRegistry.close()
    taskOwner.close()
    registry.close()
  }

  private fun checkMainThread() {
    check(Looper.myLooper() == Looper.getMainLooper()) {
      "Editor action contexts and editor state must be accessed on the main thread"
    }
  }
}

private class EditorSessionClipboardGateway(
  private val sessionId: String,
  private val editorReference: WeakReference<IDEEditor>,
) : EditorTextClipboardGateway {

  override suspend fun inspect(context: ActionContext): EditorTextClipboardSnapshot =
    withContext(Dispatchers.Main.immediate) {
      val editor = resolve(context) ?: return@withContext EditorTextClipboardSnapshot.Unavailable
      val available = !editor.isReleased && editor.isAttachedToWindow
      if (!available) return@withContext EditorTextClipboardSnapshot.Unavailable

      val editable = editor.isEnabled && editor.isEditable
      val selected = editor.cursor.isSelected
      val canPaste = editable && !readClipboardText(editor.context).isNullOrEmpty()
      EditorTextClipboardSnapshot(
        editorAvailable = true,
        editable = editable,
        canCopy = selected,
        canCut = selected && editable,
        canPaste = canPaste,
      )
    }

  override suspend fun execute(
    operation: EditorTextClipboardOperation,
    context: ActionContext,
  ): ActionResult = withContext(Dispatchers.Main.immediate) {
    val editor = resolve(context) ?: return@withContext failure(
      "editor.clipboard.session_expired",
      "The editor session is no longer available",
      retryable = true,
    )
    if (editor.isReleased || !editor.isAttachedToWindow) {
      return@withContext failure(
        "editor.clipboard.editor_unavailable",
        "The editor is no longer available for clipboard operations",
        retryable = true,
      )
    }

    val selected = editor.cursor.isSelected
    val editable = editor.isEnabled && editor.isEditable
    when (operation) {
      EditorTextClipboardOperation.COPY -> {
        if (!selected) {
          return@withContext failure(
            "editor.clipboard.selection_missing",
            "Select text before copying",
          )
        }
        // Sora's no-argument copyText() copies the current line when there is no selection.
        // Passing false is essential: this action must never silently copy an unrelated line.
        editor.copyText(false)
      }
      EditorTextClipboardOperation.CUT -> {
        if (!selected || !editable) {
          return@withContext failure(
            "editor.clipboard.cut_unavailable",
            "Cut requires a non-empty selection in an editable document",
          )
        }
        editor.cutText()
      }
      EditorTextClipboardOperation.PASTE -> {
        if (!editable) {
          return@withContext failure(
            "editor.clipboard.read_only",
            "The current editor is not editable",
          )
        }
        val text = readClipboardText(editor.context)
          ?: return@withContext failure(
            "editor.clipboard.text_unavailable",
            "The system clipboard does not contain text",
          )
        if (text.isEmpty()) {
          return@withContext failure(
            "editor.clipboard.text_empty",
            "The system clipboard contains no text to paste",
          )
        }
        // insertText replaces an active selection and does not depend on an IME InputConnection.
        editor.insertText(text, text.length)
      }
    }
    ActionResult.Success()
  }

  private fun resolve(context: ActionContext): IDEEditor? {
    if (context.editorSessionId != sessionId) return null
    return editorReference.get()
  }

  private fun readClipboardText(context: Context): String? {
    val appContext = context.applicationContext ?: context
    val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
      ?: return null
    val clip = clipboard.primaryClip ?: return null
    val description = clip.description ?: return null
    if (
      !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) &&
      !description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
    ) return null

    return buildList {
      for (index in 0 until clip.itemCount) {
        val value = clip.getItemAt(index).coerceToText(appContext)?.toString()
        if (!value.isNullOrEmpty()) add(value)
      }
    }.takeIf { it.isNotEmpty() }?.joinToString(separator = "\n")
  }

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
  ) = ActionResult.Failure(
    ActionFailure(code = code, message = message, retryable = retryable),
  )
}
