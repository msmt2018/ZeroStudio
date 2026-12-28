package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState

/** Applies an already-dispatched menu command to the current adaptive Editor App state. */
internal fun EditorAppMenuCommand.reduceInto(
    state: IdeState,
    expanded: Boolean,
) {
    when (this) {
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW -> {
            if (expanded) state.leftExpanded = !state.leftExpanded
            else state.leftOpen = !state.leftOpen
        }
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW -> {
            if (expanded) state.rightExpanded = !state.rightExpanded
            else state.rightOpen = !state.rightOpen
        }
        EditorAppMenuCommand.TOGGLE_BOTTOM_TOOL_WINDOW -> {
            state.bottomExpanded = !state.bottomExpanded
        }
        EditorAppMenuCommand.RUN_PIECE_TREE_BENCHMARK -> {
            state.bottomTool = BottomTool.ENGINE
            state.bottomExpanded = true
            state.engineRunRequest = Math.incrementExact(state.engineRunRequest)
        }
        EditorAppMenuCommand.SHOW_ACTION_RUNTIME_STATUS -> {
            state.bottomTool = BottomTool.ACTIONS
            state.bottomExpanded = true
        }
    }
}
