package com.zerostudio.idea.editorcore.app.actions

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow

/** Commands emitted by registered Editor App actions and consumed by the Compose host. */
enum class EditorAppMenuCommand {
    OPEN_FILE,
    SAVE_FILE,
    TOGGLE_PROJECT_TOOL_WINDOW,
    TOGGLE_AI_TOOL_WINDOW,
    TOGGLE_BOTTOM_TOOL_WINDOW,
    RUN_PIECE_TREE_BENCHMARK,
    SHOW_ACTION_RUNTIME_STATUS,
}

/**
 * Activity-independent command bridge. Buffered commands survive the interval between runtime
 * creation and the Compose collector starting; action handlers never retain UI objects.
 */
class EditorAppMenuCommandBus : AutoCloseable {
    private val channel = Channel<EditorAppMenuCommand>(capacity = Channel.BUFFERED)

    val commands: Flow<EditorAppMenuCommand> = channel.receiveAsFlow()

    fun publish(command: EditorAppMenuCommand): Boolean = channel.trySend(command).isSuccess

    override fun close() {
        channel.close()
    }
}