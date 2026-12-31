package com.zerostudio.idea.editorcore.app.actions

import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState
import com.zerostudio.idea.editorcore.app.LeftTool
import com.zerostudio.idea.editorcore.app.RightTool

/** Applies an already-dispatched menu command to the current adaptive Editor App state. */
internal fun EditorAppMenuCommand.reduceInto(
    state: IdeState,
    expanded: Boolean,
) {
    when (this) {
        EditorAppMenuCommand.OPEN_FILE -> {
            state.openFileRequest = Math.incrementExact(state.openFileRequest)
        }
        EditorAppMenuCommand.SAVE_FILE -> {
            state.saveFileRequest = Math.incrementExact(state.saveFileRequest)
        }
        EditorAppMenuCommand.TOGGLE_PROJECT_TOOL_WINDOW -> {
            if (state.leftTool == LeftTool.PROJECT) {
                if (expanded) state.leftExpanded = !state.leftExpanded
                else state.leftOpen = !state.leftOpen
            } else {
                state.leftTool = LeftTool.PROJECT
                if (expanded) state.leftExpanded = true
                else state.leftOpen = true
            }
        }
        EditorAppMenuCommand.TOGGLE_AI_TOOL_WINDOW -> {
            if (state.rightTool == RightTool.AI) {
                if (expanded) state.rightExpanded = !state.rightExpanded
                else state.rightOpen = !state.rightOpen
            } else {
                state.rightTool = RightTool.AI
                if (expanded) state.rightExpanded = true
                else state.rightOpen = true
            }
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