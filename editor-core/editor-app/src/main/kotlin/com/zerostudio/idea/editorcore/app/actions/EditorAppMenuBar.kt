package com.zerostudio.idea.editorcore.app.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.menubar.host.ActionMenuBarHost
import com.zerostudio.idea.editorcore.app.BottomTool
import com.zerostudio.idea.editorcore.app.IdeState

@Composable
internal fun EditorAppMenuBar(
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
internal fun ActionRuntimePanel(menuRuntime: EditorAppMenuRuntime) {
    val actionSnapshot by menuRuntime.runtime.actionSnapshots.collectAsState()
    val activeTaskCount = menuRuntime.runtime.activeTaskCount
    val menus = menuRuntime.registry.menus.value

    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("Actions Runtime", style = MaterialTheme.typography.titleSmall)
        Text("Registered actions: ${actionSnapshot.actions.size}", style = MaterialTheme.typography.bodySmall)
        Text("Registered menus: ${menus.size}", style = MaterialTheme.typography.bodySmall)
        Text(
            "Active tasks: $activeTaskCount / ${menuRuntime.runtime.maxActiveTasks}",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Runtime: ${if (menuRuntime.runtime.isClosed) "closed" else "running"}",
            style = MaterialTheme.typography.bodySmall,
        )
        menus.forEach { menu ->
            Text("Menu · ${menu.title}", style = MaterialTheme.typography.labelMedium)
            Text(menu.tree.id.value, style = MaterialTheme.typography.labelSmall)
        }
        Text("Registered actions", style = MaterialTheme.typography.labelMedium)
        actionSnapshot.actions.forEach { action ->
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(action.definition.title, style = MaterialTheme.typography.bodySmall)
                Text(
                    action.definition.id.value,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
