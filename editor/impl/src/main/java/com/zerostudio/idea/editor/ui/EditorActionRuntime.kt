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
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.context.ActionSelectionSnapshot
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
import kotlinx.coroutines.Dispatchers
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
  private val providerRegistration = providerRegistry.register(
    EditorTextClipboardActionProvider(
      EditorSessionClipboardGateway(sessionId, editorReference),
    ),
  )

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

  override fun close() {
    if (!closed.compareAndSet(false, true)) return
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
      val canPaste = editable && readClipboardText(editor.context) != null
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
    if (editor.isReleased || !editor.isAttachedToWindow || !editor.isEnabled) {
      return@withContext failure(
        "editor.clipboard.editor_unavailable",
        "The editor is no longer available for clipboard operations",
        retryable = true,
      )
    }

    val selected = editor.cursor.isSelected
    val editable = editor.isEditable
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
    }.takeIf(List<String>::isNotEmpty)?.joinToString(separator = "\n")
  }

  private fun failure(
    code: String,
    message: String,
    retryable: Boolean = false,
  ) = ActionResult.Failure(
    ActionFailure(code = code, message = message, retryable = retryable),
  )
}
