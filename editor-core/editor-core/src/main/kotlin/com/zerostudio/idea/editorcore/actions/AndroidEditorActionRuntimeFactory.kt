package com.zerostudio.idea.editorcore.actions

import android.content.Context
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.editorcore.clipboard.AndroidEditorClipboardPort
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

/**
 * Creates an EditorActionRuntime with the production Android clipboard adapter.
 *
 * The factory retains only application Context. Each call creates an independent runtime and
 * clipboard port; the caller owns that runtime and must close it with the corresponding editor
 * host lifetime. Dispatchers remain injected so tests and hosts can enforce their threading policy.
 */
class AndroidEditorActionRuntimeFactory(
  context: Context,
  private val dispatchers: ActionExecutionDispatchers,
  private val clipboardDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
  private val taskDispatcher: CoroutineDispatcher = dispatchers.main,
) {
  private val applicationContext = context.applicationContext

  /** Creates a fresh runtime; this factory does not retain or manage created runtimes. */
  fun create(): EditorActionRuntime = EditorActionRuntime(
    dispatchers = dispatchers,
    clipboard = AndroidEditorClipboardPort(
      context = applicationContext,
      clipboardDispatcher = clipboardDispatcher,
    ),
    taskDispatcher = taskDispatcher,
  )
}
