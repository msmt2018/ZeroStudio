/*
 * This file is part of ZeroStudio.
 * Copyright (C) 2026 android_zero
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package com.zerostudio.idea.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.zerostudio.idea.preferences.internal.GeneralPreferences
import com.zerostudio.idea.repository.materials.JavaDecompilerRuntime
import com.zerostudio.idea.resources.localization.LocaleProvider

/**
 * Native Compose implementation of General settings. Existing GeneralPreferences keys remain the
 * source of truth for non-theme settings so upgrades preserve all user choices.
 *
 * Global appearance controls live exclusively in PersonalizationScreen and are applied by the
 * ComposeBaseActivity root. This screen must not maintain a second theme repository or controls.
 */
@Composable
fun GeneralSettingsScreen(
  modifier: Modifier = Modifier,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  var openLastProject by remember { mutableStateOf(GeneralPreferences.autoOpenProjects) }
  var confirmProjectOpen by remember { mutableStateOf(GeneralPreferences.confirmProjectOpen) }
  var useSystemShell by remember { mutableStateOf(GeneralPreferences.useSystemShell) }
  var autoExpand by remember { mutableStateOf(GeneralPreferences.treeAutoExpandSingleChild) }
  var rememberExpanded by remember { mutableStateOf(GeneralPreferences.treeRememberExpandedState) }
  var selectedLocale by remember { mutableStateOf(GeneralPreferences.selectedLocale) }
  var selectedDecompiler by remember { mutableStateOf(GeneralPreferences.decompilerEngine) }

  val decompilers = remember {
    listOf("vineflower", "fernflower", "jadx", "cfr")
      .filter(JavaDecompilerRuntime::isEngineAvailable)
  }
  val locales = remember { LocaleProvider.SUPPORTED_LOCALES.keys.toList() }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    item {
      TextButton(onClick = onBack) { Text("Back to Settings") }
      Text("General", style = MaterialTheme.typography.headlineMedium)
      Text("Interface", style = MaterialTheme.typography.titleMedium)
    }
    item {
      SettingsChoiceRow(
        title = "Language",
        value = selectedLocale ?: "System default",
        choices = listOf("System default") + locales,
        onSelected = { label ->
          selectedLocale = if (label == "System default") null else label
          GeneralPreferences.selectedLocale = selectedLocale
        },
      )
    }
    item {
      SettingsChoiceRow(
        title = "Java decompiler",
        value = selectedDecompiler,
        choices = decompilers,
        onSelected = { label ->
          selectedDecompiler = label
          GeneralPreferences.decompilerEngine = label
        },
      )
    }
    item { Text("Project", style = MaterialTheme.typography.titleMedium) }
    item {
      SettingsSwitchRow("Open last projects automatically", openLastProject) {
        openLastProject = it
        GeneralPreferences.autoOpenProjects = it
      }
    }
    item {
      SettingsSwitchRow("Confirm before opening a project", confirmProjectOpen) {
        confirmProjectOpen = it
        GeneralPreferences.confirmProjectOpen = it
      }
    }
    item {
      SettingsSwitchRow("Automatically expand single-child folders", autoExpand) {
        autoExpand = it
        GeneralPreferences.treeAutoExpandSingleChild = it
      }
    }
    item {
      SettingsSwitchRow("Remember expanded folder state", rememberExpanded) {
        rememberExpanded = it
        GeneralPreferences.treeRememberExpandedState = it
      }
    }
    item { Text("Terminal", style = MaterialTheme.typography.titleMedium) }
    item {
      SettingsSwitchRow("Use system shell", useSystemShell) {
        useSystemShell = it
        GeneralPreferences.useSystemShell = it
      }
    }
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  OutlinedCard(Modifier.fillMaxWidth()) {
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
      Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
  }
}

@Composable
private fun SettingsChoiceRow(
  title: String,
  value: String,
  choices: List<String>,
  onSelected: (String) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  OutlinedCard(Modifier.fillMaxWidth()) {
    Row(
      Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      androidx.compose.foundation.layout.Box {
        TextButton(onClick = { expanded = true }) { Text("Change") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
          choices.forEach { choice ->
            DropdownMenuItem(
              text = { Text(choice) },
              onClick = {
                expanded = false
                onSelected(choice)
              },
            )
          }
        }
      }
    }
  }
}
