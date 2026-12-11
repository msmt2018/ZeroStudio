package com.zerostudio.idea.editor.api.command

import java.util.ArrayList
import java.util.Collections

/**
 * Executes an immutable, ordered snapshot of command handlers.
 *
 * The chain is a dispatch primitive, not a registry: it does not assign handler identities,
 * resolve duplicate registrations, enable/disable extensions, or own handler lifetimes.
 *
 * Handlers are invoked sequentially in the exact order supplied to the constructor. A handler
 * returning [CommandResult.NotHandled] declines the command and allows the next handler to run.
 * Every other [CommandResult] is terminal and is returned unchanged. If every handler declines,
 * or the chain is empty, [execute] returns [CommandResult.NotHandled].
 *
 * Exceptions are not converted into result values. In particular, coroutine cancellation is
 * propagated unchanged and immediately stops dispatch. A handler that wants to report an ordinary
 * execution failure as a value must return [CommandResult.Failed].
 *
 * The handler list is defensively copied at construction. Later changes to the caller's list do
 * not affect dispatch order or membership. The handlers themselves remain caller-owned; closing
 * this chain does not close or otherwise dispose them.
 */
class EditorCommandHandlerChain(handlers: List<EditorCommandHandler>) {
  private val handlers: List<EditorCommandHandler> =
    Collections.unmodifiableList(ArrayList(handlers))

  /**
   * Dispatches [command] until a handler accepts it or returns a terminal result.
   *
   * This method does not catch exceptions, translate cancellation, or retry a handler. Callers
   * must not concurrently mutate handler state unless the handler implementation supports it.
   */
  suspend fun execute(command: EditorCommand): CommandResult {
    for (handler in handlers) {
      when (val result = handler.execute(command)) {
        CommandResult.NotHandled -> Unit
        else -> return result
      }
    }
    return CommandResult.NotHandled
  }
}
