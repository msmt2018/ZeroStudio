/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.zerostudio.idea.preferences.internal.DevOpsPreferences

/** Native Compose UI backed by the existing developer preference keys. */
@Composable
fun DeveloperSettingsScreen(modifier: Modifier = Modifier) {
  var dumpLogs by remember { mutableStateOf(DevOpsPreferences.dumpLogs) }
  var logSender by remember { mutableStateOf(DevOpsPreferences.logsenderEnabled) }

  Column(
    modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    Text("Debugging", style = MaterialTheme.typography.titleLarge)
    DeveloperSwitch(
      title = "Enable diagnostic log export",
      summary = "Allow diagnostic logs to be collected for troubleshooting.",
      checked = dumpLogs
    ) {
      dumpLogs = it
      DevOpsPreferences.dumpLogs = it
    }
    DeveloperSwitch(
      title = "Enable log sender",
      summary = "Enable the diagnostic log sender service.",
      checked = logSender
    ) {
      logSender = it
      DevOpsPreferences.logsenderEnabled = it
    }
    Text(
      "These controls preserve the existing preference keys and defaults. Other developer tools remain in their existing compatibility destinations until their runtime actions are migrated.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant
    )
  }
}

@Composable
private fun DeveloperSwitch(
  title: String,
  summary: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit
) {
  Row(
    modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically
  ) {
    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
      Text(title, style = MaterialTheme.typography.bodyLarge)
      Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
