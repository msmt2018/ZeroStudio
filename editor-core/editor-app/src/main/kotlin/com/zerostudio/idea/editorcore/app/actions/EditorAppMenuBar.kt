package com.zerostudio.idea.editorcore.app.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState
import com.zerostudio.idea.actions.compose.menubar.host.ActionMenuBarHost

@Composable
fun EditorAppMenuBar(
    state: IdeState,
    expanded: Boolean,
    menuRuntime: EditorAppMenuRuntime,
) {
    LaunchedEffect(menuRuntime, state, expanded) {
        menuRuntime.commandBus.commands.collect { command ->
            when (command) {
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
    }

    ActionMenuBarHost(
        registry = menuRuntime.registry,
        runtime = menuRuntime.runtime,
        owner = menuRuntime.taskOwner,
        context = menuRuntime.context,
    )
}

@Composable
fun ActionRuntimePanel(menuRuntime: EditorAppMenuRuntime) {
    val actionSnapshot by menuRuntime.runtime.actionSnapshots.collectAsState()
    val tasks by menuRuntime.runtime.taskSnapshots.collectAsState()
    val menus = menuRuntime.registry.menus.value

    androidx.compose.foundation.layout.Column(
        modifier = androidx.compose.ui.Modifier
            .fillMaxWidth()
            .padding(12.dp),
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(5.dp),
    ) {
        androidx.compose.material3.Text(
            "Actions Runtime",
            style = androidx.compose.material3.MaterialTheme.typography.titleSmall,
        )
        androidx.compose.material3.Text(
            "Registered actions: ${actionSnapshot.actions.size}",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        )
        androidx.compose.material3.Text(
            "Registered menus: ${menus.size}",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        )
        androidx.compose.material3.Text(
            "Active tasks: ${tasks.count { it.isActive }} / ${menuRuntime.runtime.maxActiveTasks}",
            style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        )
        menus.forEach { menu ->
            androidx.compose.material3.Text(
                "Menu · ${menu.title} · ${menu.tree.id}",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
            )
        }
    }
}
