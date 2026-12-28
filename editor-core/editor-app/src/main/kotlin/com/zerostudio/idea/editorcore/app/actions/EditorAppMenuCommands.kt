package com.zerostudio.idea.editorcore.app.actions

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Commands emitted by registered Editor App actions and consumed by the Compose host. */
enum class EditorAppMenuCommand {
    TOGGLE_PROJECT_TOOL_WINDOW,
    TOGGLE_AI_TOOL_WINDOW,
    TOGGLE_BOTTOM_TOOL_WINDOW,
    RUN_PIECE_TREE_BENCHMARK,
    SHOW_ACTION_RUNTIME_STATUS,
}

/**
 * Activity-independent command bridge. Action handlers retain this bridge, never an Activity,
 * Compose state holder, View, or editor widget.
 */
class EditorAppMenuCommandBus {
    private val mutableCommands = MutableSharedFlow<EditorAppMenuCommand>(
        extraBufferCapacity = 32,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    val commands: SharedFlow<EditorAppMenuCommand> = mutableCommands.asSharedFlow()

    fun publish(command: EditorAppMenuCommand): Boolean = mutableCommands.tryEmit(command)
}
