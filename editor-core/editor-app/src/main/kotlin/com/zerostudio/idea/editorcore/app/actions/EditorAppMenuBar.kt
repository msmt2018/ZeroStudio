package com.zerostudio.idea.editorcore.app.actions

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.actions.compose.menubar.host.ActionMenuBarHost
import com.zerostudio.idea.actions.compose.menubar.model.ActionMenuBarStyle
import com.zerostudio.idea.editorcore.app.IdeState

@Composable
internal fun EditorAppMenuBar(
    state: IdeState,
    expanded: Boolean,
    menuRuntime: EditorAppMenuRuntime,
) {
    val currentExpanded by rememberUpdatedState(expanded)
    LaunchedEffect(menuRuntime, state) {
        menuRuntime.commandBus.commands.collect { command ->
            command.reduceInto(state, currentExpanded)
        }
    }

    ActionMenuBarHost(
        registry = menuRuntime.registry,
        modifier = Modifier.fillMaxWidth(),
        runtime = menuRuntime.runtime,
        owner = menuRuntime.taskOwner,
        context = menuRuntime.context,
        style = ActionMenuBarStyle.Compact,
    )
}

@Composable
internal fun ActionRuntimePanel(menuRuntime: EditorAppMenuRuntime) {
    val actionSnapshot by menuRuntime.runtime.actionSnapshots.collectAsState()
    val tasks by menuRuntime.runtime.taskSnapshots.collectAsState()
    val menus = menuRuntime.registry.menus.value

    Column(
        modifier = Modifier.fillMaxWidth().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text("Actions Runtime", style = MaterialTheme.typography.titleSmall)
        Text("Registered actions: ${actionSnapshot.actions.size}", style = MaterialTheme.typography.bodySmall)
        Text("Registered menus: ${menus.size}", style = MaterialTheme.typography.bodySmall)
        Text(
            "Retained tasks: ${tasks.size}",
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