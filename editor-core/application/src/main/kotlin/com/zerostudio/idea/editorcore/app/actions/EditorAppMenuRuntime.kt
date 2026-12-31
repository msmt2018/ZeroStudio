package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.actions.compose.menubar.registry.ActionMenuBarRegistration
import com.zerostudio.idea.actions.compose.menubar.registry.DefaultActionMenuBarRegistry
import com.zerostudio.idea.actions.core.context.ActionContext
import com.zerostudio.idea.actions.core.execution.ActionExecutionDispatchers
import com.zerostudio.idea.actions.core.model.ActionContextId
import com.zerostudio.idea.actions.core.model.ActionRevision
import com.zerostudio.idea.actions.core.provider.ActionProviderRegistration
import com.zerostudio.idea.actions.core.runtime.ActionRuntime
import com.zerostudio.idea.actions.core.task.ActionTaskOwner
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Activity-scoped composition of the existing ActionRuntime and menu registry.
 *
 * This object owns only framework-neutral Actions services and registration leases. The Compose
 * host borrows these services; Activity.onDestroy closes them in reverse dependency order.
 */
class EditorAppMenuRuntime(
    ownerId: String,
    dispatchers: ActionExecutionDispatchers = ActionExecutionDispatchers(
        main = Dispatchers.Main.immediate,
        cpu = Dispatchers.Default,
        io = Dispatchers.IO,
        inherit = Dispatchers.Default,
    ),
) : AutoCloseable {
    val commandBus = EditorAppMenuCommandBus()
    val registry = DefaultActionMenuBarRegistry()
    val runtime = ActionRuntime(dispatchers = dispatchers)
    val taskOwner = ActionTaskOwner(ownerId)
    val context = ActionContext(
        id = ActionContextId("editor-app.main"),
        revision = ActionRevision.ZERO,
        windowId = ownerId,
    )

    private val closed = AtomicBoolean(false)
    private val actionRegistration: ActionProviderRegistration =
        runtime.registerProvider(EditorAppActionProvider(commandBus))
    private val menuRegistration: ActionMenuBarRegistration =
        EditorAppMenuBarProvider.register(registry)

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        var failure: Throwable? = null
        fun closeResource(closeable: AutoCloseable) {
            try {
                closeable.close()
            } catch (closeFailure: Throwable) {
                if (failure == null) failure = closeFailure else failure?.addSuppressed(closeFailure)
            }
        }
        closeResource(menuRegistration)
        closeResource(actionRegistration)
        closeResource(taskOwner)
        closeResource(registry)
        closeResource(runtime)
        closeResource(commandBus)
        failure?.let { throw it }
    }
}
